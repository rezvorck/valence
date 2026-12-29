<?php
/**
 * The catalogue of the site's sticker packs (index.json beside this file), handed over as it is - uncached: the site's
 * CDN keeps static files for long and ignores query strings and no-cache requests (18 Dec 2026), while a CDN does not
 * cache a script's answer that says no-store. The app asks this address; the packs' archives and icons are renamed when
 * they change (a new name is a new object for the CDN). Reads index.json only, writes nothing. Needs PHP 7.4+.
 */
header('Content-Type: application/json; charset=utf-8');
header('Cache-Control: no-store, max-age=0');
header('X-Robots-Tag: noindex');
readfile(__DIR__ . '/index.json');
