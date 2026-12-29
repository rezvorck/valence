<?php
/**
 * Valence push gateway: a Matrix homeserver's Sygnal-shaped notify request -> Google FCM (HTTP v1 API).
 *
 * Runs behind the nginx location of the path the homeserver prescribes, /_matrix/push/v1/notify, which passes
 * PUSH_GATEWAY_OK 1; any other way in is a 404. The pusher's data.secret (the homeserver hands every key of a pusher's
 * data but url to the gateway) is compared with VALENCE_PUSH_SECRET when config.php defines it. Needs the config file
 * outside the web root and the Firebase service-account JSON beside it (or in VALENCE_PUSH_DIR); PHP 7.4+ with curl
 * and openssl. Writes nothing but its error log beside itself.
 */

declare(strict_types=1);

const CONFIG = '/var/www/rezvorck/data/config.php'; // outside the web root
require_once CONFIG;

// The directory VALENCE_PUSH_DIR names in the config file, else the config file's own.
define('PUSH_DIR', defined('VALENCE_PUSH_DIR') && is_string(VALENCE_PUSH_DIR) && VALENCE_PUSH_DIR !== '' ? rtrim(VALENCE_PUSH_DIR, '/') : dirname(CONFIG));

const APP_ID = 'ru.rezvorck.valence.fcm'; // the app_id the pusher is registered with
const SERVICE_ACCOUNT_FILE = PUSH_DIR . '/service-account.json'; // the service-account key, as downloaded
const LOG_FILE = __DIR__ . '/valence-push.log'; // errors only
define('TOKEN_CACHE', sys_get_temp_dir() . '/valence-push-' . substr(md5(__FILE__), 0, 12) . '.token'); // the OAuth2 access token with its expiry
const MAX_LOG_BYTES = 1048576;
const CONNECT_TIMEOUT = 2; // seconds
const TIMEOUT = 3;

/** Errors only: a failed request, a token FCM refused, Google unreachable. Nothing about the pushes that went well. */
function log_error(string $line): void {
	if (is_file(LOG_FILE) && filesize(LOG_FILE) > MAX_LOG_BYTES) {
		@unlink(LOG_FILE);
	}
	@file_put_contents(LOG_FILE, gmdate('c') . ' ' . $line . "\n", FILE_APPEND | LOCK_EX);
}

/** Base64url without padding. */
function b64url(string $raw): string {
	return rtrim(strtr(base64_encode($raw), '+/', '-_'), '=');
}

/** The service account: its project id names the FCM project, its key signs the token request. */
function service_account(): array {
	static $account = null;
	if ($account === null) {
		$account = json_decode((string) file_get_contents(SERVICE_ACCOUNT_FILE), true);
		if (!is_array($account) || empty($account['client_email']) || empty($account['private_key']) || empty($account['project_id'])) {
			throw new RuntimeException('the service account file is missing, unreadable or incomplete');
		}
	}
	return $account;
}

/** A fresh OAuth2 access token for the Firebase Messaging scope, cached for its lifetime minus a minute. */
function access_token(): string {
	if (is_file(TOKEN_CACHE)) {
		$cached = json_decode((string) file_get_contents(TOKEN_CACHE), true);
		if (is_array($cached) && (int) ($cached['exp'] ?? 0) > time() + 60 && !empty($cached['token']) && is_string($cached['token'])) {
			return $cached['token'];
		}
	}
	$account = service_account();
	$now = time();
	$header = b64url((string) json_encode(['alg' => 'RS256', 'typ' => 'JWT']));
	$claims = b64url((string) json_encode([
		'iss' => $account['client_email'],
		'scope' => 'https://www.googleapis.com/auth/firebase.messaging',
		'aud' => 'https://oauth2.googleapis.com/token',
		'iat' => $now,
		'exp' => $now + 3600,
	]));
	$signature = '';
	if (!openssl_sign($header . '.' . $claims, $signature, (string) $account['private_key'], OPENSSL_ALGO_SHA256)) {
		throw new RuntimeException('the service-account key does not sign');
	}
	$assertion = $header . '.' . $claims . '.' . b64url($signature);
	$response = http_post('https://oauth2.googleapis.com/token', http_build_query([
		'grant_type' => 'urn:ietf:params:oauth:grant-type:jwt-bearer',
		'assertion' => $assertion,
	]), 'application/x-www-form-urlencoded', '');
	if ($response['status'] !== 200 || empty($response['json']['access_token']) || !is_string($response['json']['access_token'])) {
		throw new RuntimeException('the token request answered ' . $response['status']);
	}
	$token = $response['json']['access_token'];
	@file_put_contents(TOKEN_CACHE, (string) json_encode(['token' => $token, 'exp' => $now + (int) ($response['json']['expires_in'] ?? 3600)]), LOCK_EX);
	return $token;
}

function http_post(string $url, string $body, string $contentType, string $bearer): array {
	$curl = curl_init($url);
	$headers = ['Content-Type: ' . $contentType, 'Content-Length: ' . strlen($body)];
	if ($bearer !== '') {
		$headers[] = 'Authorization: Bearer ' . $bearer;
	}
	curl_setopt_array($curl, [
		CURLOPT_POST => true,
		CURLOPT_POSTFIELDS => $body,
		CURLOPT_HTTPHEADER => $headers,
		CURLOPT_RETURNTRANSFER => true,
		CURLOPT_TIMEOUT => TIMEOUT,
		CURLOPT_CONNECTTIMEOUT => CONNECT_TIMEOUT,
	]);
	$raw = curl_exec($curl);
	$status = (int) curl_getinfo($curl, CURLINFO_RESPONSE_CODE);
	curl_close($curl);
	return ['status' => $status, 'json' => json_decode((string) $raw, true), 'raw' => (string) $raw];
}

/** One FCM data message. False only when FCM refused the token for good (the pusher is then rejected); a transient failure keeps it. */
function send(string $token, string $device, array $data): bool {
	$message = ['message' => ['token' => $device, 'android' => ['priority' => 'HIGH'], 'data' => $data]];
	// once; a second time with a fresh token when the old one was refused
	for ($attempt = 0; $attempt < 2; $attempt++) {
		$response = http_post('https://fcm.googleapis.com/v1/projects/' . service_account()['project_id'] . '/messages:send', (string) json_encode($message), 'application/json', $token);
		$status = $response['status'];
		$raw = $response['raw'];
		if ($status === 200) {
			return true;
		}
		if ($status === 0) {
			log_error('fcm is unreachable from this server: ' . substr($raw, 0, 120));
			return true; // not the token's fault
		}
		$statusDetail = (string) ($response['json']['error']['status'] ?? '');
		if ($status === 401 || $status === 403) {
			@unlink(TOKEN_CACHE);
			if ($attempt === 0) {
				$token = access_token();
				continue;
			}
			log_error('fcm refused the token: ' . $status . ' ' . substr($raw, 0, 200));
			return false;
		}
		if ($status === 404 || $status === 400 || in_array($statusDetail, ['NOT_FOUND', 'INVALID_ARGUMENT', 'UNREGISTERED'], true)) {
			log_error('fcm does not know the device any more: ' . substr($device, 0, 12) . '… (' . $status . ' ' . $statusDetail . ')');
			return false;
		}
		log_error('fcm answered ' . $status . ' ' . substr($raw, 0, 200));
		return true; // a transient failure: the pusher stays
	}
	return true;
}

// nginx passes PUSH_GATEWAY_OK only from its location; without it the script is a 404.
if (($_SERVER['PUSH_GATEWAY_OK'] ?? '') !== '1') {
	http_response_code(404);
	exit;
}
$secret = defined('VALENCE_PUSH_SECRET') && is_string(VALENCE_PUSH_SECRET) ? VALENCE_PUSH_SECRET : '';

header('Content-Type: application/json; charset=utf-8');

if (($_SERVER['REQUEST_METHOD'] ?? '') !== 'POST') {
	echo '{"rejected":[]}'; // not a POST: nothing to do
	exit;
}

$raw = (string) file_get_contents('php://input');
if (strlen($raw) > 65536) { // one notification is a few KB
	http_response_code(413);
	echo '{"rejected":[]}';
	exit;
}
$request = json_decode($raw, true);
$notification = is_array($request) ? ($request['notification'] ?? null) : null;
if (!is_array($notification)) {
	http_response_code(400);
	echo '{"rejected":[]}';
	exit;
}
if (!empty($request['check'])) {
	// the check before the first device: the key is in place and Google gives it a token
	try {
		if (!is_dir(PUSH_DIR)) {
			throw new RuntimeException('the directory ' . PUSH_DIR . ' does not exist');
		}
		if (!is_file(SERVICE_ACCOUNT_FILE)) {
			throw new RuntimeException('the directory ' . PUSH_DIR . ' has no service-account.json');
		}
		if (!is_readable(SERVICE_ACCOUNT_FILE)) {
			throw new RuntimeException('service-account.json in ' . PUSH_DIR . ' is not readable by PHP (owner or mode)');
		}
		if (!is_writable(__DIR__)) {
			throw new RuntimeException('the script\'s directory is not writable by PHP (the error log)');
		}
		if (!is_writable(sys_get_temp_dir())) {
			throw new RuntimeException('the OS temp directory is not writable by PHP (the token cache)');
		}
		access_token();
		echo json_encode(['rejected' => [], 'check' => 'ok', 'project' => service_account()['project_id']], JSON_UNESCAPED_SLASHES);
	} catch (Throwable $error) {
		http_response_code(500);
		echo json_encode(['rejected' => [], 'check' => $error->getMessage()], JSON_UNESCAPED_SLASHES);
	}
	exit;
}
$devices = is_array($notification['devices'] ?? null) ? $notification['devices'] : [];
if ($devices === []) {
	echo '{"rejected":[]}'; // no devices: a monitor's call, or an empty batch
	exit;
}
if (!is_dir(PUSH_DIR) || !is_file(SERVICE_ACCOUNT_FILE)) {
	log_error('failed: ' . PUSH_DIR . ' (or the service account in it) is missing');
	http_response_code(500);
	echo '{"rejected":[]}';
	exit;
}

$counts = is_array($notification['counts'] ?? null) ? $notification['counts'] : [];
$data = [
	'event_id' => (string) ($notification['event_id'] ?? ''),
	'room_id' => (string) ($notification['room_id'] ?? ''),
	'type' => (string) ($notification['type'] ?? ''),
	'unread' => (string) ($counts['unread'] ?? 0),
	'missed' => (string) ($counts['missed'] ?? 0),
];

$rejected = [];
// only this app's devices; Google is asked only when there is one
$keys = [];
foreach ($devices as $device) {
	// a pushkey is an FCM token; the pusher's data carries the gateway's secret
	if (!(is_array($device) && ($device['app_id'] ?? '') === APP_ID && is_string($device['pushkey'] ?? null)
		&& preg_match('/^[A-Za-z0-9:_\-.=]{20,256}$/', $device['pushkey']) === 1)) {
		continue;
	}
	// a device without the secret is not ours to serve: skipped, never rejected (a rejected key makes the homeserver drop the pusher)
	if ($secret !== '' && (!is_array($device['data'] ?? null) || !hash_equals($secret, (string) ($device['data']['secret'] ?? '')))) {
		continue;
	}
	$keys[] = $device['pushkey'];
}
if ($keys === []) {
	http_response_code($secret !== '' ? 403 : 200); // nothing of ours: no Google, no log
	echo '{"rejected":[]}';
	exit;
}
if (count($keys) > 100) { // one request carries one user's devices
	log_error('refused: ' . count($keys) . ' devices in one request from ' . ($_SERVER['REMOTE_ADDR'] ?? '?'));
	http_response_code(413);
	echo '{"rejected":[]}';
	exit;
}
try {
	if ($keys !== []) {
		$token = access_token();
	}
	foreach ($keys as $key) {
		if (!send($token, $key, $data)) {
			$rejected[] = $key;
		}
	}
} catch (Throwable $error) {
	log_error('failed: ' . $error->getMessage());
	http_response_code(500);
	echo '{"rejected":[]}';
	exit;
}

echo json_encode(['rejected' => $rejected]);
