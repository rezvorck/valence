package ru.rezvorck.valence.data;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import ru.rezvorck.valence.util.Live;

public final class Db {
	private final Map<String, Live<Long>> tables = new ConcurrentHashMap<>();

	public Live<Long> watch(String table) {
		return tables.computeIfAbsent(table, key -> new Live<>());
	}

	public void touch(String... tables) {
		long tick = System.nanoTime();
		for (String table : tables) {
			watch(table).post(tick);
		}
	}
}
