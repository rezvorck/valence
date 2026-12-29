package ru.rezvorck.valence.data;

import androidx.room.Entity;
import androidx.room.Index;

@Entity(tableName = "device_keys", primaryKeys = {"userId", "deviceId"}, indices = {@Index(value = {"userId"})})
public class DeviceKeyEntity {
	@androidx.annotation.NonNull
	public String userId = "";
	@androidx.annotation.NonNull
	public String deviceId = "";
	public String algorithms = "[]";
	public String curve25519;
	public String ed25519;
	public String displayName;
	public boolean blocked;

	public boolean verified;

	public boolean crossSigned;
}
