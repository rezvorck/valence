package ru.rezvorck.valence.util;

import java.util.ArrayList;
import java.util.List;

public final class RingBuffer<T> {
	private final Object[] items;
	private int head;
	private int size;

	public RingBuffer(int capacity) {
		if (capacity <= 0) {
			throw new IllegalArgumentException("capacity must be positive, got " + capacity);
		}
		items = new Object[capacity];
	}

	public synchronized void add(T item) {
		int capacity = items.length;
		items[(head + size) % capacity] = item;
		if (size < capacity) {
			size++;
		} else {
			head = (head + 1) % capacity;
		}
	}

	public synchronized int size() {
		return size;
	}

	public synchronized int capacity() {
		return items.length;
	}

	@SuppressWarnings("unchecked")
	public synchronized T newest() {
		return size == 0 ? null : (T) items[(head + size - 1) % items.length];
	}

	@SuppressWarnings("unchecked")
	public synchronized List<T> snapshot() {
		List<T> copy = new ArrayList<>(size);
		for (int i = 0; i < size; i++) {
			copy.add((T) items[(head + i) % items.length]);
		}
		return copy;
	}

	public synchronized void clear() {
		for (int i = 0; i < items.length; i++) {
			items[i] = null;
		}
		head = 0;
		size = 0;
	}
}
