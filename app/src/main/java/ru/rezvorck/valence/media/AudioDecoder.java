package ru.rezvorck.valence.media;

import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;

import androidx.annotation.Nullable;

import ru.rezvorck.valence.util.Logger;

public final class AudioDecoder {
	private static final String TAG = "Media";

	private static final long LIMIT_US = 10L * 60 * 1000 * 1000;

	private static final int IDLE_ROUNDS = 2000;

	private AudioDecoder() {}

	@Nullable
	public static float[] bars(File file, int bars) {
		MediaExtractor extractor = new MediaExtractor();
		MediaCodec codec = null;
		try {
			extractor.setDataSource(file.getPath());
			MediaFormat format = null;
			for (int track = 0; track < extractor.getTrackCount(); track++) {
				MediaFormat candidate = extractor.getTrackFormat(track);
				String mime = candidate.getString(MediaFormat.KEY_MIME);
				if (mime != null && mime.startsWith("audio/")) {
					format = candidate;
					extractor.selectTrack(track);
					break;
				}
			}
			if (format == null) {
				return null;
			}
			codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME));
			codec.configure(format, null, null, 0);
			codec.start();
			Waveform.Meter meter = new Waveform.Meter(rate(format), channels(format));
			MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
			boolean inputEnded = false;
			int idle = 0;
			while (idle++ < IDLE_ROUNDS) {
				if (!inputEnded) {
					int input = codec.dequeueInputBuffer(10_000);
					if (input >= 0) {
						ByteBuffer buffer = codec.getInputBuffer(input);
						int read = buffer == null ? -1 : extractor.readSampleData(buffer, 0);
						if (read < 0) {
							codec.queueInputBuffer(input, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
							inputEnded = true;
						} else {
							codec.queueInputBuffer(input, 0, read, extractor.getSampleTime(), 0);
							extractor.advance();
						}
					}
				}
				int output = codec.dequeueOutputBuffer(info, 10_000);
				if (output < 0) {
					continue;
				}
				idle = 0;
				if (info.size > 0 && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
					ByteBuffer buffer = codec.getOutputBuffer(output);
					if (buffer != null) {
						ShortBuffer samples = buffer.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
						short[] chunk = new short[samples.remaining()];
						samples.get(chunk);
						meter.feed(chunk, chunk.length);
					}
					if (info.presentationTimeUs > LIMIT_US) {
						break;
					}
				}
				codec.releaseOutputBuffer(output, false);
				if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
					break;
				}
			}
			return Waveform.bars(meter.windows(), bars);
		} catch (IOException | RuntimeException e) {
			Logger.w(TAG, "the sound could not be decoded for its waveform", e);
			return null;
		} finally {
			if (codec != null) {
				try {
					codec.stop();
				} catch (RuntimeException ignored) {
				}
				codec.release();
			}
			extractor.release();
		}
	}

	private static int rate(MediaFormat format) {
		try {
			return format.getInteger(MediaFormat.KEY_SAMPLE_RATE);
		} catch (RuntimeException e) {
			return 48000;
		}
	}

	private static int channels(MediaFormat format) {
		try {
			return format.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
		} catch (RuntimeException e) {
			return 1;
		}
	}
}
