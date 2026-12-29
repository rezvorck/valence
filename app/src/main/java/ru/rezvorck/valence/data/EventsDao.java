package ru.rezvorck.valence.data;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Transaction;

import java.util.List;

@Dao
public interface EventsDao {
	@Insert(onConflict = OnConflictStrategy.IGNORE)
	void insertAll(List<EventEntity> events);

	@Insert(onConflict = OnConflictStrategy.REPLACE)
	void upsert(EventEntity event);

	@Query("SELECT COALESCE(MAX(serverOrder), 1000000000) FROM events WHERE roomId = :roomId")
	long maxServerOrder(String roomId);

	@Query("SELECT COALESCE(MIN(serverOrder), 1000000000) FROM events WHERE roomId = :roomId AND serverOrder > 0")
	long minServerOrder(String roomId);

	@Query("SELECT * FROM events WHERE roomId = :roomId AND serverOrder > 0 ORDER BY serverOrder ASC LIMIT 1")
	EventEntity oldest(String roomId);

	@Query("SELECT * FROM events WHERE roomId = :roomId AND serverOrder = :order")
	EventEntity at(String roomId, long order);

	@Query("SELECT COALESCE(MIN(serverOrder), 0) FROM events WHERE roomId = :roomId AND serverOrder > :order")
	long orderAbove(String roomId, long order);

	@Query("SELECT * FROM events WHERE type LIKE '%beacon_info' AND serverOrder > 0")
	List<EventEntity> liveShares();

	@Query("UPDATE events SET serverOrder = :order WHERE roomId = :roomId AND eventId = :eventId")
	void move(String roomId, String eventId, long order);

	@Query("SELECT DISTINCT roomId FROM events")
	List<String> rooms();

	@Query("SELECT * FROM events WHERE roomId = :roomId AND serverOrder > 0 ORDER BY serverOrder ASC")
	List<EventEntity> ordered(String roomId);

	@Transaction
	default int repairReversed() {
		int fixed = 0;
		for (String room : rooms()) {
			List<EventEntity> all = ordered(room);
			int i = 0;
			while (i < all.size()) {
				int j = i;
				while (j + 1 < all.size() && all.get(j + 1).originServerTs < all.get(j).originServerTs) {
					j++;
				}
				int length = j - i + 1;
				boolean bounded = (i == 0 || all.get(i - 1).originServerTs <= all.get(j).originServerTs)
						&& (j + 1 >= all.size() || all.get(j + 1).originServerTs >= all.get(i).originServerTs);
				if (length >= 3 && bounded) {
					for (int k = 0; k < length; k++) {
						move(room, all.get(i + k).eventId, all.get(j - k).serverOrder);
					}
					fixed += length;
				}
				i = j + 1;
			}
		}
		return fixed;
	}

	@Query("SELECT COALESCE(MIN(serverOrder), 0) FROM events WHERE roomId = :roomId AND serverOrder > :order AND stateKey IS NULL AND originServerTs > :ts")
	long firstNewer(String roomId, long order, long ts);

	@Query("UPDATE events SET serverOrder = serverOrder + 1 WHERE roomId = :roomId AND serverOrder >= :from")
	void shiftFrom(String roomId, long from);

	@Transaction
	default int repairLiveShares() {
		int moved = 0;
		for (EventEntity share : liveShares()) {
			long above = orderAbove(share.roomId, share.serverOrder);
			EventEntity next = above <= 0 ? null : at(share.roomId, above);
			if (next != null && next.originServerTs + 60 * 60 * 1000L < share.originServerTs) {
				long at = firstNewer(share.roomId, share.serverOrder, share.originServerTs);
				if (at > 0) {
					shiftFrom(share.roomId, at);
				} else {
					at = maxServerOrder(share.roomId) + 1;
				}
				move(share.roomId, share.eventId, at);
				moved++;
			}
		}
		return moved;
	}

	@Query("UPDATE events SET serverOrder = serverOrder + :shift WHERE roomId = :roomId")
	void shiftOrders(String roomId, long shift);

	@Query("DELETE FROM events WHERE serverOrder <= 0 AND (stateKey IS NULL OR decryptionStatus = 0)")
	int deleteUnordered();

	@Query("SELECT * FROM events WHERE roomId = :roomId AND serverOrder > 0 ORDER BY serverOrder DESC LIMIT :limit")
	List<EventEntity> latest(String roomId, int limit);

	@Query("SELECT * FROM events WHERE roomId = :roomId AND type = :type AND stateKey IS NOT NULL AND serverOrder > 0 ORDER BY serverOrder ASC")
	List<EventEntity> stateEventsOf(String roomId, String type);

	@Query("SELECT * FROM events WHERE roomId = :roomId AND stateKey IS NOT NULL AND serverOrder > 0 ORDER BY serverOrder ASC")
	List<EventEntity> stateEvents(String roomId);

	@Query("SELECT COUNT(*) FROM events WHERE roomId = :roomId AND type IN ('org.matrix.msc4075.rtc.notification', 'org.matrix.msc4075.call.notify', 'm.call.notify', 'm.call.invite') AND sender != :self AND redacted = 0 AND serverOrder > :after AND serverOrder > :consumed")
	int countCallNotificationsAfter(String roomId, long after, long consumed, String self);

	@Query("SELECT MAX(serverOrder) FROM events WHERE roomId = :roomId AND type IN ('org.matrix.msc4075.rtc.notification', 'org.matrix.msc4075.call.notify', 'm.call.notify', 'm.call.invite') AND sender != :self AND redacted = 0")
	Long maxCallNotificationOrder(String roomId, String self);

	@Query("SELECT * FROM events WHERE roomId = :roomId AND type NOT LIKE '%member%' AND redacted = 0 AND (type LIKE 'm.call.%' OR type IN ('org.matrix.msc4075.call.notify', 'org.matrix.msc4075.rtc.notification', 'org.matrix.msc3079.call_intent', 'org.matrix.msc3401.call', 'org.matrix.msc4310.rtc.decline')) ORDER BY originServerTs DESC LIMIT 1")
	EventEntity lastCallSignal(String roomId);

	@Query("SELECT * FROM events WHERE roomId = :roomId AND type NOT LIKE '%member%' AND redacted = 0 AND (type LIKE 'm.call.%' OR type IN ('org.matrix.msc4075.call.notify', 'org.matrix.msc4075.rtc.notification', 'org.matrix.msc3079.call_intent', 'org.matrix.msc3401.call', 'org.matrix.msc4310.rtc.decline')) AND type NOT IN ('m.call.hangup', 'm.call.reject', 'org.matrix.msc4310.rtc.decline') ORDER BY originServerTs DESC LIMIT 1")
	EventEntity lastCallStart(String roomId);

	@Query("SELECT * FROM events WHERE roomId = :roomId AND serverOrder > 0 AND serverOrder < :before ORDER BY serverOrder DESC LIMIT :limit")
	List<EventEntity> before(String roomId, long before, int limit);

	@Query("SELECT * FROM events WHERE roomId = :roomId AND serverOrder > 0 AND serverOrder > :after ORDER BY serverOrder ASC LIMIT :limit")
	List<EventEntity> after(String roomId, long after, int limit);

	@Query("SELECT * FROM events WHERE roomId = :roomId AND serverOrder > 0 AND ((type = 'm.room.message' AND content LIKE '%geo_uri%') OR type = 'm.beacon' OR type = 'org.matrix.msc3672.beacon') ORDER BY serverOrder ASC")
	List<EventEntity> locations(String roomId);

	@Query("SELECT * FROM events WHERE roomId = :roomId AND serverOrder > 0 AND serverOrder >= :from ORDER BY serverOrder ASC")
	List<EventEntity> from(String roomId, long from);

	@Query("SELECT * FROM events WHERE roomId = :roomId AND serverOrder > 0 AND serverOrder >= :from AND serverOrder <= :to ORDER BY serverOrder ASC")
	List<EventEntity> fromTo(String roomId, long from, long to);

	@Query("SELECT * FROM events WHERE roomId = :roomId AND eventId = :eventId")
	EventEntity get(String roomId, String eventId);

	@Query("DELETE FROM events WHERE roomId = :roomId AND transactionId = :transactionId AND eventId LIKE '~%'")
	void deleteByTransaction(String roomId, String transactionId);

	@Query("UPDATE events SET sendState = :state WHERE roomId = :roomId AND transactionId = :transactionId")
	void setSendState(String roomId, String transactionId, String state);

	@Query("UPDATE OR REPLACE events SET eventId = :eventId, sendState = NULL WHERE roomId = :roomId AND transactionId = :transactionId AND eventId LIKE '~%'")
	void adoptServerId(String roomId, String transactionId, String eventId);

	@Query("UPDATE events SET unsignedJson = :unsigned, originServerTs = :ts WHERE roomId = :roomId AND eventId = :eventId")
	void mergeServerCopy(String roomId, String eventId, String unsigned, long ts);

	@Query("UPDATE events SET redacted = 1 WHERE roomId = :roomId AND eventId = :eventId")
	void markRedacted(String roomId, String eventId);

	@Query("UPDATE events SET content = :content WHERE roomId = :roomId AND eventId = :eventId")
	void setContent(String roomId, String eventId, String content);

	@Query("UPDATE events SET type = :type, content = :content, decryptionStatus = :status WHERE roomId = :roomId AND eventId = :eventId")
	void setDecrypted(String roomId, String eventId, String type, String content, int status);

	@Query("SELECT COUNT(*) FROM events WHERE roomId = :roomId AND type = 'm.room.encrypted' AND redacted = 0")
	int undecryptableCount(String roomId);

	@Query("SELECT roomId, content FROM events WHERE decryptionStatus IN (2, 4) AND type = 'm.room.encrypted' AND redacted = 0")
	List<EventText> failedEncrypted();

	@Query("UPDATE events SET decryptionStatus = 3 WHERE decryptionStatus = 2 AND type = 'm.room.encrypted' AND redacted = 0")
	int retryFailed();

	@Query("SELECT * FROM events WHERE decryptionStatus = 3 AND type = 'm.room.encrypted' AND redacted = 0 ORDER BY roomId, serverOrder")
	List<EventEntity> pendingEncrypted();

	@Query("SELECT roomId, content FROM events WHERE type = 'm.room.message'")
	List<EventText> messageTexts();

	@Query("SELECT * FROM events WHERE type = 'm.room.message' AND redacted = 0")
	List<EventEntity> allMessageEvents();

	@Query("SELECT * FROM events WHERE roomId = :roomId AND type = 'm.room.message' AND serverOrder > 0 ORDER BY serverOrder ASC")
	List<EventEntity> messageEvents(String roomId);

	@Query("DELETE FROM events")
	void deleteAll();
}
