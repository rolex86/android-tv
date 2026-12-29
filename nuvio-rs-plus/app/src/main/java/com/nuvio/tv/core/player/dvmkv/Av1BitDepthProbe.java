package com.nuvio.tv.core.player.dvmkv;

import androidx.media3.common.util.UnstableApi;
import androidx.media3.container.ObuParser;
import java.nio.ByteBuffer;
import java.util.List;

/**
 * Read AV1 bit depth without decoding or modifying samples. Returns 0 when unknown.
 * An 8-bit result also requires the 4:2:0, non-monochrome layout used by dav1d's GL path.
 * See AV1 ISOBMFF codec configuration record and AV1 sequence_header_obu syntax.
 */
@UnstableApi
public final class Av1BitDepthProbe {
  public static final int MAX_SAMPLE_PREFIX = 64 * 1024;
  private static final int MAX_SEQUENCE_HEADER = 4096;

  private Av1BitDepthProbe() {}

  public static int fromInitializationData(List<byte[]> data) {
    if (data == null) return 0;
    int depth = 0;
    for (byte[] bytes : data) {
      int candidate = fromCodecPrivate(bytes);
      if (candidate == 0) continue;
      if (depth != 0 && candidate != depth) return 0;
      depth = candidate;
    }
    return depth;
  }

  public static int fromCodecPrivate(byte[] data) {
    if (data == null || data.length == 0) return 0;
    if ((data[0] & 0xff) != 0x81) return fromSample(data);
    if (data.length < 4) return 0;
    int profile = (data[1] & 0xff) >>> 5;
    int flags = data[2] & 0xff;
    int delay = data[3] & 0xff;
    boolean high = (flags & 0x40) != 0;
    boolean twelve = (flags & 0x20) != 0;
    if (profile > 2 || (delay & 0xe0) != 0
        || ((delay & 0x10) == 0 && (delay & 0x0f) != 0)
        || (twelve && (!high || profile != 2))) return 0;
    int depth = twelve ? 12 : high ? 10 : 8;
    if (depth == 8 && (profile != 0 || (flags & 0x1c) != 0x0c || (flags & 3) == 3)) {
      return 0;
    }
    // When a sequence OBU accompanies the configuration record, corroborate the header.
    // Malformed or contradictory extra configuration must not enable an 8-bit GL output.
    if (data.length > 4) {
      int sequence = fromObus(data, 4, Math.min(data.length, 4 + MAX_SAMPLE_PREFIX));
      if (sequence != depth) return 0;
    }
    return depth;
  }

  public static int fromSample(byte[] data) {
    if (data == null) return 0;
    return fromObus(data, 0, Math.min(data.length, MAX_SAMPLE_PREFIX));
  }

  private static int fromObus(byte[] data, int start, int end) {
    int pos = start;
    try {
      while (pos < end) {
        int obuStart = pos;
        int header = data[pos++] & 0xff;
        if ((header & 0x81) != 0) return 0; // forbidden or reserved bit
        int type = (header >>> 3) & 15;
        if ((header & 4) != 0) {
          if (pos >= end || (data[pos++] & 7) != 0) return 0;
        }
        // Only accept explicitly sized OBUs in a potentially truncated prefix.
        if ((header & 2) == 0) return 0;
        long size = 0;
        boolean complete = false;
        for (int i = 0; i < 8 && pos < end; i++) {
          int value = data[pos++] & 0xff;
          size |= (long) (value & 127) << (7 * i);
          if ((value & 128) == 0) {
            complete = true;
            break;
          }
        }
        if (!complete || size > end - pos) return 0;
        int next = pos + (int) size;
        if (type == ObuParser.OBU_SEQUENCE_HEADER) {
          if (size == 0 || size > MAX_SEQUENCE_HEADER) return 0;
          ByteBuffer unit = ByteBuffer.wrap(data, obuStart, next - obuStart).slice();
          List<ObuParser.Obu> units = ObuParser.split(unit);
          if (units.size() != 1) return 0;
          ObuParser.SequenceHeader seq = ObuParser.SequenceHeader.parse(units.get(0));
          // Media3 1.8 does not fully parse decoder-model operating parameters.
          if (seq == null || seq.decoderModelInfoPresentFlag || seq.seqProfile > 2) return 0;
          int depth = seq.twelveBit ? 12 : seq.highBitdepth ? 10 : 8;
          if (depth == 8 && (seq.seqProfile != 0 || seq.monochrome
              || !seq.subsamplingX || !seq.subsamplingY
              || (seq.transferCharacteristics & 0xff) == 16
              || (seq.transferCharacteristics & 0xff) == 18)) return 0;
          return depth;
        }
        if (type == ObuParser.OBU_FRAME_HEADER || type == ObuParser.OBU_FRAME) return 0;
        pos = next;
      }
    } catch (RuntimeException malformed) {
      // Invalid/truncated bitstreams retain the original rendering path.
      return 0;
    }
    return 0;
  }
}
