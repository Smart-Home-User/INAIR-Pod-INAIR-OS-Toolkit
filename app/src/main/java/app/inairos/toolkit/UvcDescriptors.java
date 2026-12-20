package app.inairos.toolkit;

import java.util.ArrayList;
import java.util.List;

/**
 * Reads a USB Video Class camera's descriptors (as UsbDeviceConnection.getRawDescriptors returns
 * them) and picks how to stream it: the uncompressed YUY2 format, the frame size closest to
 * 640 x 480 at up to 30 fps, the isochronous endpoint and its alternate settings. Pure; no Android.
 */
final class UvcDescriptors {
    static final int WANT_WIDTH = 640, WANT_HEIGHT = 480;
    /** 30 fps in 100 ns units. */
    static final int WANT_INTERVAL = 333_333;
    private static final int CS_INTERFACE = 0x24, VC = 1, VS = 2;
    private static final int VC_HEADER = 0x01, VC_OUTPUT_TERMINAL = 0x03, VC_SELECTOR_UNIT = 0x04,
            VC_PROCESSING_UNIT = 0x05, VC_EXTENSION_UNIT = 0x06, VC_ENCODING_UNIT = 0x07, VS_INPUT_HEADER = 0x01, VS_FORMAT_UNCOMPRESSED = 0x04,
            VS_FRAME_UNCOMPRESSED = 0x05, VS_FORMAT_MJPEG = 0x06;
    private static final byte[] YUY2 = {'Y', 'U', 'Y', '2'};

    /** One isochronous alternate setting of the streaming interface. */
    record Alt(int setting, int packetBytes) {}

    record Frame(int index, int width, int height, int interval) {}

    /** What to stream, or why not ({@link #problem} non-empty). */
    static final class Choice {
        int controlInterface = -1, streamInterface = -1, endpoint = -1, bcdUvc;
        int formatIndex = -1;
        /** The processing unit (brightness, contrast...) and its bmControls bits; -1 if none. */
        int processingUnit = -1;
        long processingControls;
        Frame frame;
        /** Every YUY2 frame size the camera offers, smallest first; one entry per size. */
        final List<Frame> frames = new ArrayList<>();
        boolean mjpegOnly;
        final List<Alt> alts = new ArrayList<>();
        String problem = "";

        boolean usable() { return problem.isEmpty(); }

        /** Streams {@code width} x {@code height} instead, if the camera offers it. */
        boolean select(int width, int height) {
            for (Frame candidate : frames) {
                if (candidate.width == width && candidate.height == height) { frame = candidate; return true; }
            }
            return false;
        }

        /** Bytes the device must send per frame. */
        int frameBytes() { return frame == null ? 0 : frame.width * frame.height * 2; }

        /** VS_PROBE/COMMIT length for this camera's UVC version. */
        int probeLength() { return bcdUvc >= 0x0150 ? 48 : bcdUvc >= 0x0110 ? 34 : 26; }

        /** The smallest alternate setting whose packets carry {@code payload} bytes; else the largest. */
        Alt altFor(int payload) {
            Alt best = null, largest = null;
            for (Alt alt : alts) {
                if (largest == null || alt.packetBytes > largest.packetBytes) largest = alt;
                if (alt.packetBytes >= payload && (best == null || alt.packetBytes < best.packetBytes)) best = alt;
            }
            return best != null ? best : largest;
        }
    }

    /** The probe/commit request for this choice: hint "frame interval fixed", format, frame, interval. */
    static byte[] probe(Choice choice) {
        byte[] data = new byte[choice.probeLength()];
        data[0] = 1;
        data[2] = (byte) choice.formatIndex;
        data[3] = (byte) choice.frame.index;
        putInt(data, 4, choice.frame.interval);
        return data;
    }

    /** dwMaxPayloadTransferSize from a probe the device returned, or -1. */
    static int maxPayload(byte[] probe) {
        return probe == null || probe.length < 26 ? -1 : readInt(probe, 22);
    }

    /** wMaxPacketSize decoded: base size times high-bandwidth transactions per microframe. */
    static int packetBytes(int maxPacketSize) {
        return (maxPacketSize & 0x7ff) * (1 + ((maxPacketSize >> 11) & 3));
    }

    static Choice parse(byte[] raw) {
        Choice choice = new Choice();
        if (raw == null) { choice.problem = "No camera details"; return choice; }
        int iface = -1, alt = -1, cls = -1, sub = -1, yuyFormat = -1, terminalLink = -1;
        boolean mjpeg = false;
        // The control chain: each terminal/unit's (first) source, and the processing units' controls.
        int[] source = new int[256];
        java.util.Arrays.fill(source, -1);
        long[] puControls = new long[256];
        boolean[] processing = new boolean[256];
        int processingCount = 0, lastProcessing = -1;
        Frame best = null;
        for (int at = 0; at + 2 <= raw.length; ) {
            int length = raw[at] & 0xff, type = raw[at + 1] & 0xff;
            if (length < 2 || at + length > raw.length) break;
            if (type == 4 && length >= 9) {
                iface = raw[at + 2] & 0xff; alt = raw[at + 3] & 0xff;
                cls = raw[at + 5] & 0xff; sub = raw[at + 6] & 0xff;
                if (cls == 14 && sub == VC && choice.controlInterface < 0) choice.controlInterface = iface;
                if (cls == 14 && sub == VS && choice.streamInterface < 0) choice.streamInterface = iface;
            } else if (type == 5 && length >= 7 && cls == 14 && sub == VS && iface == choice.streamInterface) {
                int address = raw[at + 2] & 0xff, attributes = raw[at + 3] & 0x03;
                int packet = packetBytes(readShort(raw, at + 4));
                if (attributes == 1 && (address & 0x80) != 0 && alt > 0 && packet > 0) {
                    if (choice.endpoint < 0) choice.endpoint = address;
                    if (address == choice.endpoint) choice.alts.add(new Alt(alt, packet));
                }
            } else if (type == CS_INTERFACE && length >= 3 && cls == 14) {
                int subtype = raw[at + 2] & 0xff;
                if (sub == VC && subtype == VC_HEADER && length >= 5) choice.bcdUvc = readShort(raw, at + 3);
                else if (sub == VC && subtype == VC_PROCESSING_UNIT && length >= 8) {
                    int id = raw[at + 3] & 0xff, size = raw[at + 7] & 0xff;
                    source[id] = raw[at + 4] & 0xff;
                    if (size > 0 && 8 + size <= length && !processing[id]) {
                        long bits = 0;
                        for (int i = 0; i < Math.min(size, 8); i++) bits |= (long) (raw[at + 8 + i] & 0xff) << (8 * i);
                        processing[id] = true;
                        puControls[id] = bits;
                        processingCount++;
                        lastProcessing = id;
                    }
                } else if (sub == VC && subtype == VC_OUTPUT_TERMINAL && length >= 9) {
                    source[raw[at + 3] & 0xff] = raw[at + 7] & 0xff;
                } else if (sub == VC && (subtype == VC_SELECTOR_UNIT || subtype == VC_ENCODING_UNIT) && length >= 6) {
                    source[raw[at + 3] & 0xff] = raw[at + (subtype == VC_SELECTOR_UNIT ? 5 : 4)] & 0xff;
                } else if (sub == VC && subtype == VC_EXTENSION_UNIT && length >= 23 && (raw[at + 21] & 0xff) > 0) {
                    source[raw[at + 3] & 0xff] = raw[at + 22] & 0xff;
                }
                else if (sub == VS && iface == choice.streamInterface) {
                    if (subtype == VS_INPUT_HEADER && length >= 9 && terminalLink < 0) terminalLink = raw[at + 8] & 0xff;
                    if (subtype == VS_INPUT_HEADER && length >= 7 && choice.endpoint < 0) choice.endpoint = raw[at + 6] & 0xff;
                    else if (subtype == VS_FORMAT_MJPEG) mjpeg = true;
                    else if (subtype == VS_FORMAT_UNCOMPRESSED && length >= 21) {
                        boolean yuy2 = true;
                        for (int i = 0; i < 4; i++) if (raw[at + 5 + i] != YUY2[i]) yuy2 = false;
                        if (yuy2 && yuyFormat < 0) yuyFormat = raw[at + 3] & 0xff;
                    } else if (subtype == VS_FRAME_UNCOMPRESSED && length >= 26 && yuyFormat > 0
                            && formatOwns(raw, at, yuyFormat)) {
                        Frame frame = frame(raw, at, length);
                        if (frame != null && better(frame, best)) best = frame;
                        if (frame != null) addFrame(choice.frames, frame);
                    }
                }
            }
            at += length;
        }
        // Picture controls belong to the processing unit on the streamed video's own chain: from the
        // stream's output terminal back toward the camera. Without a readable chain, only a camera
        // with a single processing unit gets them.
        int unit = -1;
        for (int id = terminalLink, steps = 0; id >= 0 && steps < 16; id = source[id], steps++) {
            if (processing[id]) { unit = id; break; }
        }
        if (unit < 0 && processingCount == 1) unit = lastProcessing;
        if (unit >= 0) { choice.processingUnit = unit; choice.processingControls = puControls[unit]; }
        if (choice.controlInterface < 0 || choice.streamInterface < 0) { choice.problem = "Not a USB video camera"; return choice; }
        if (yuyFormat <= 0 || best == null) {
            choice.mjpegOnly = mjpeg;
            choice.problem = mjpeg ? "Needs an uncompressed (YUY2) camera" : "Unsupported video format";
            return choice;
        }
        if (choice.endpoint < 0 || choice.alts.isEmpty()) { choice.problem = "No video stream endpoint"; return choice; }
        choice.formatIndex = yuyFormat;
        choice.frame = best;
        return choice;
    }

    /**
     * Frames follow their format descriptor, so a frame belongs to the YUY2 format when the last
     * format seen before it is that one. Walk back to find it.
     */
    private static boolean formatOwns(byte[] raw, int frameAt, int formatIndex) {
        int owner = -1;
        for (int at = 0; at < frameAt; ) {
            int length = raw[at] & 0xff;
            if (length < 2) return false;
            if ((raw[at + 1] & 0xff) == CS_INTERFACE && length >= 4) {
                int subtype = raw[at + 2] & 0xff;
                if (subtype == VS_FORMAT_UNCOMPRESSED || subtype == VS_FORMAT_MJPEG
                        || subtype == 0x10 || subtype == 0x0C) owner = subtype == VS_FORMAT_UNCOMPRESSED ? raw[at + 3] & 0xff : -1;
            }
            at += length;
        }
        return owner == formatIndex;
    }

    /** A frame with the interval closest to 30 fps that it supports (never faster than 30). */
    private static Frame frame(byte[] raw, int at, int length) {
        int width = readShort(raw, at + 5), height = readShort(raw, at + 7);
        int types = raw[at + 25] & 0xff, interval = readInt(raw, at + 21);
        if (width <= 0 || height <= 0) return null;
        if (types == 0 && length >= 38) {
            int min = readInt(raw, at + 26), max = readInt(raw, at + 30);
            interval = Math.max(min, Math.min(max, WANT_INTERVAL));
        } else if (types > 0 && length >= 26 + 4 * types) {
            // The fastest rate that isn't above 30 fps; if every rate is faster, the slowest one.
            int atMost30 = -1, slowest = -1;
            for (int i = 0; i < types; i++) {
                int value = readInt(raw, at + 26 + 4 * i);
                if (value <= 0) continue;
                if (value >= WANT_INTERVAL && (atMost30 < 0 || value < atMost30)) atMost30 = value;
                if (value > slowest) slowest = value;
            }
            if (atMost30 > 0) interval = atMost30; else if (slowest > 0) interval = slowest;
        }
        if (interval <= 0) interval = WANT_INTERVAL;
        return new Frame(raw[at + 3] & 0xff, width, height, interval);
    }

    /** Keeps one frame per size (the faster one), ordered by pixel count. */
    private static void addFrame(List<Frame> frames, Frame frame) {
        for (int i = 0; i < frames.size(); i++) {
            Frame known = frames.get(i);
            if (known.width == frame.width && known.height == frame.height) {
                if (frame.interval < known.interval) frames.set(i, frame);
                return;
            }
        }
        long pixels = (long) frame.width * frame.height;
        int at = 0;
        while (at < frames.size() && (long) frames.get(at).width * frames.get(at).height <= pixels) at++;
        frames.add(at, frame);
    }

    /** Frames per second for a frame interval in 100 ns units, rounded. */
    static int fps(int interval) {
        return interval <= 0 ? 0 : Math.max(1, Math.round(10_000_000f / interval));
    }

    /** Exactly 640 x 480 wins; otherwise the size closest to it in pixel count. */
    private static boolean better(Frame candidate, Frame current) {
        if (current == null) return true;
        long want = (long) WANT_WIDTH * WANT_HEIGHT;
        long a = Math.abs((long) candidate.width * candidate.height - want);
        long b = Math.abs((long) current.width * current.height - want);
        if (a != b) return a < b;
        return candidate.interval < current.interval;
    }

    static int readShort(byte[] data, int at) { return (data[at] & 0xff) | (data[at + 1] & 0xff) << 8; }
    static int readInt(byte[] data, int at) {
        return (data[at] & 0xff) | (data[at + 1] & 0xff) << 8 | (data[at + 2] & 0xff) << 16 | (data[at + 3] & 0xff) << 24;
    }
    private static void putInt(byte[] data, int at, int value) {
        for (int i = 0; i < 4; i++) data[at + i] = (byte) (value >> 8 * i);
    }

    private UvcDescriptors() {}
}
