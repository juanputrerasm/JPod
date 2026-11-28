package com.mtm2.jpod.io.track;

import java.util.ArrayList;
import java.util.List;

/**
 * Reads a Community Patch 4 race rules file, {@code WORLD\<level>.CPX} ("MCPX" version
 * 1), into the text the preview shows: the mode, laps, time-out and wall timings, the
 * checkpoint box table, the walls and the lead-in courses.
 *
 * <p>The byte layout is OpenPhotex's ({@code src/mtm/cpx.ts}) and this reader follows
 * its {@code readCpx}: little-endian, a 32-byte header, a 16-byte directory entry a
 * chunk, the first entry of an id wins, record sizes come from the file, and a defect in
 * one chunk leaves the others readable. Whether the map is valid for its mode is the
 * game's business and is not checked here. CP4's developer documented the format in
 * notes for OpenMTM2 and provided no source code.
 */
public final class CpxRaceRules {

    private static final int HEADER = 32;
    private static final int DIRECTORY_ENTRY = 16;
    private static final int RULE_SIZE = 32;
    private static final int CHUNK_HEAD = 8;
    private static final int BOX_STRIDE = 24;
    private static final int WALL_STRIDE = 48;
    private static final int POINT_STRIDE = 24;
    private static final int COURSE_STRIDE = 8;
    private static final int MAX_BOXES = 800;
    private static final int MAX_WALLS = 64;
    private static final int MAX_POINTS = 8192;
    private static final int MAX_COURSES = 5;
    private static final int WALL_NAME_LENGTH = 32;

    private CpxRaceRules() {}

    /** {@code true} when the payload starts with the {@code MCPX} magic. */
    public static boolean isCpx(byte[] data) {
        return data != null && data.length >= 4
                && data[0] == 'M' && data[1] == 'C' && data[2] == 'P' && data[3] == 'X';
    }

    /** The preview text for a .CPX payload. Never throws; what cannot be read is listed. */
    public static String describe(byte[] data) {
        byte[] b = data == null ? new byte[0] : data;
        List<String> problems = new ArrayList<>();
        StringBuilder out = new StringBuilder(4096);
        int len = b.length;
        if (len < HEADER || !isCpx(b)) {
            problems.add("CPX: not an MCPX file");
            out.append("Not an MCPX race rules file\n");
            return finish(out, problems);
        }
        int major = u16(b, 4);
        int minor = u16(b, 6);
        out.append("MCPX race rules ").append(major).append('.').append(minor).append('\n');
        if (major > 1) {
            problems.add("CPX: major version " + major + " needs a newer reader");
            return finish(out, problems);
        }
        long headerSize = u32(b, 8);
        long count = u32(b, 12);
        if (headerSize < HEADER || headerSize > len || count > (len - headerSize) / DIRECTORY_ENTRY) {
            problems.add("CPX: the chunk directory does not fit the file");
            return finish(out, problems);
        }

        out.append("\nChunks: ").append(count).append('\n');
        List<long[]> firsts = new ArrayList<>();
        List<String> firstIds = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            int e = (int) headerSize + i * DIRECTORY_ENTRY;
            String id = idAt(b, e);
            long version = u32(b, e + 4);
            long offset = u32(b, e + 8);
            long size = u32(b, e + 12);
            out.append("  ").append(padRight(id, 6)).append("version ").append(version)
                    .append("  offset ").append(offset).append("  size ").append(size).append('\n');
            if (!firstIds.contains(id)) {
                firstIds.add(id);
                firsts.add(new long[] {version, offset, size});
            }
        }

        if (!firstIds.contains("RULE")) problems.add("CPX: no RULE chunk");
        if (!firstIds.contains("CPBX")) problems.add("CPX: no CPBX chunk");

        long[] rule = usable(b, firstIds, firsts, "RULE", RULE_SIZE, problems);
        out.append("\nRules\n");
        if (rule == null) {
            out.append("  (none)\n");
        } else {
            int o = (int) rule[1];
            int mode = u16(b, o);
            int laps = u16(b, o + 2);
            long timeout = u32(b, o + 4);
            long penalty = u32(b, o + 8);
            long rearm = u32(b, o + 12);
            out.append("  Mode          ").append(mode).append(" (").append(modeName(mode)).append(")\n");
            out.append("  Laps          ").append(laps);
            if (mode == 1 && laps == 0) out.append(" (looped, laps from the menu)");
            else if (mode == 1 && laps == 1) out.append(" (one run)");
            out.append('\n');
            out.append("  Time-out      ").append(timeout).append(" ms");
            if (timeout == 0) out.append(" (laps x 90 s)");
            out.append('\n');
            out.append("  Wall penalty  ").append(penalty).append(" ms\n");
            out.append("  Wall re-arm   ").append(rearm).append(" ms\n");
        }

        long[] cpbx = usable(b, firstIds, firsts, "CPBX", CHUNK_HEAD, problems);
        long[] boxes = cpbx == null ? null
                : list(b, cpbx, "CPBX", MAX_BOXES, BOX_STRIDE, "checkpoint boxes", problems);
        if (boxes == null) {
            out.append("\nCheckpoint boxes: none\n");
        } else {
            out.append("\nCheckpoint boxes: ").append(boxes[0]).append('\n');
            out.append("  Box  Slot  Role       Split     Lane  Line  Heading      X ft      Y ft      Z ft\n");
            for (int i = 0; i < boxes[0]; i++) {
                int r = (int) (boxes[2] + i * boxes[1]);
                out.append("  ").append(padLeft(String.valueOf(i + 1), 3))
                        .append("  ").append(padLeft(String.valueOf(u16(b, r)), 4))
                        .append("  ").append(padRight(roleName(b[r + 2] & 0xFF), 9))
                        .append("  ").append(padRight(splitName(b[r + 3] & 0xFF), 8))
                        .append("  ").append(padLeft(String.valueOf(b[r + 4] & 0xFF), 4))
                        .append("  ").append(padRight((b[r + 5] & 1) != 0 ? "yes" : "no", 4))
                        .append("  ").append(padLeft(degrees(u16(b, r + 6)), 7))
                        .append("  ").append(padLeft(feet(i32(b, r + 8)), 8))
                        .append("  ").append(padLeft(feet(i32(b, r + 12)), 8))
                        .append("  ").append(padLeft(feet(i32(b, r + 16)), 8))
                        .append('\n');
            }
        }

        if (firstIds.contains("WALL") && !firstIds.contains("WPNT")) {
            problems.add("CPX: a WALL chunk without a WPNT chunk");
        }
        long[] wall = usable(b, firstIds, firsts, "WALL", CHUNK_HEAD, problems);
        long[] wpnt = usable(b, firstIds, firsts, "WPNT", CHUNK_HEAD, problems);
        long[] walls = wall == null ? null
                : list(b, wall, "WALL", MAX_WALLS, WALL_STRIDE, "walls", problems);
        long[] points = wpnt == null ? null
                : list(b, wpnt, "WPNT", MAX_POINTS, POINT_STRIDE, "wall points", problems);
        if (walls == null) {
            out.append("\nWalls: none\n");
        } else {
            out.append("\nWalls: ").append(walls[0]);
            if (points != null) out.append(" (").append(points[0]).append(" points)");
            out.append('\n');
            if (walls[0] > 0) {
                out.append("  Wall  Name                             Points            Side     Closed  Line  Thickness ft  Height ft\n");
            }
            for (int i = 0; i < walls[0]; i++) {
                int r = (int) (walls[2] + i * walls[1]);
                StringBuilder name = new StringBuilder();
                for (int k = 0; k < WALL_NAME_LENGTH - 1 && b[r + k] != 0; k++) {
                    name.append((char) (b[r + k] & 0xFF));
                }
                long first = u32(b, r + 32);
                int pointCount = u16(b, r + 36);
                int flags = b[r + 39] & 0xFF;
                String range = pointCount == 0 ? "none"
                        : first + "-" + (first + pointCount - 1) + " (" + pointCount + ")";
                out.append("  ").append(padLeft(String.valueOf(i + 1), 4))
                        .append("  ").append(padRight(name.toString(), 31))
                        .append("  ").append(padRight(range, 16))
                        .append("  ").append(padRight(sideName(b[r + 38] & 0xFF), 7))
                        .append("  ").append(padRight((flags & 1) != 0 ? "yes" : "no", 6))
                        .append("  ").append(padRight((flags & 2) != 0 ? "no" : "yes", 4))
                        .append("  ").append(padLeft(feet(i32(b, r + 40)), 12))
                        .append("  ").append(padLeft(feet(i32(b, r + 44)), 9))
                        .append('\n');
            }
        }

        long[] cour = usable(b, firstIds, firsts, "COUR", CHUNK_HEAD, problems);
        long[] courses = cour == null ? null
                : list(b, cour, "COUR", MAX_COURSES, COURSE_STRIDE, "lead-in courses", problems);
        if (courses == null) {
            out.append("\nLead-in courses: none\n");
        } else {
            out.append("\nLead-in courses: ").append(courses[0]).append('\n');
            for (int i = 0; i < courses[0]; i++) {
                int r = (int) (courses[2] + i * courses[1]);
                out.append("  Course ").append(b[r] & 0xFF)
                        .append((b[r + 1] & 1) != 0 ? ", first pass only" : "")
                        .append(", then course ").append(b[r + 2] & 0xFF).append('\n');
            }
        }
        return finish(out, problems);
    }

    private static String finish(StringBuilder out, List<String> problems) {
        if (!problems.isEmpty()) {
            out.append("\nProblems\n");
            for (String problem : problems) {
                out.append("  ").append(problem).append('\n');
            }
        }
        return out.toString();
    }

    /** {version, offset, size} of the first entry of {@code id}, when it can be read. */
    private static long[] usable(byte[] b, List<String> ids, List<long[]> entries, String id, int min,
            List<String> problems) {
        int index = ids.indexOf(id);
        if (index < 0) return null;
        long[] e = entries.get(index);
        if (e[0] != 1) {
            problems.add("CPX: " + id + " chunk version " + e[0] + " is not readable");
            return null;
        }
        if (e[1] > b.length || e[2] > b.length - e[1] || e[2] < min) {
            problems.add("CPX: the " + id + " chunk runs past the end of the file or is too small");
            return null;
        }
        return e;
    }

    /** {count, record size, first record} of a chunk's records, or null with the defect. */
    private static long[] list(byte[] b, long[] e, String id, int cap, int stride, String what,
            List<String> problems) {
        int o = (int) e[1];
        long n = u32(b, o);
        int s = u16(b, o + 4);
        if (n > cap) {
            problems.add("CPX: " + n + " " + what + ", more than the " + cap + " the format allows");
            return null;
        }
        if (s < stride || n > (e[2] - CHUNK_HEAD) / s) {
            problems.add("CPX: the " + id + " records do not fit their chunk");
            return null;
        }
        return new long[] {n, s, o + CHUNK_HEAD};
    }

    private static String modeName(int mode) {
        return switch (mode) {
            case 1 -> "new-style drag";
            case 2 -> "Parallel race";
            case 3 -> "race with split checkpoints";
            default -> "unknown";
        };
    }

    private static String roleName(int role) {
        return switch (role) {
            case 1 -> "pre-stage";
            case 2 -> "stage";
            case 3 -> "launch";
            case 4 -> "finish";
            case 5 -> "gate";
            default -> "role " + role;
        };
    }

    private static String splitName(int split) {
        return switch (split) {
            case 0 -> "none";
            case 1 -> "any copy";
            case 2 -> "per lane";
            default -> "split " + split;
        };
    }

    private static String sideName(int side) {
        return switch (side) {
            case 0 -> "none";
            case 1 -> "inside";
            case 2 -> "outside";
            default -> "side " + side;
        };
    }

    /** 1/256 ft as feet with two decimals, rounded half away from zero. */
    static String feet(long units) {
        long hundredths = (Math.abs(units) * 100 + 128) / 256;
        return (units < 0 && hundredths != 0 ? "-" : "") + (hundredths / 100) + "."
                + (hundredths % 100 < 10 ? "0" : "") + (hundredths % 100);
    }

    /** 1/65536 turn as degrees with one decimal, rounded half up; a full turn reads 0.0. */
    static String degrees(int psi) {
        long tenths = (((long) psi * 3600 + 32768) / 65536) % 3600;
        return (tenths / 10) + "." + (tenths % 10);
    }

    private static String padLeft(String s, int width) {
        return s.length() >= width ? s : " ".repeat(width - s.length()) + s;
    }

    private static String padRight(String s, int width) {
        return s.length() >= width ? s : s + " ".repeat(width - s.length());
    }

    private static String idAt(byte[] b, int o) {
        return new String(new char[] {
                (char) (b[o] & 0xFF), (char) (b[o + 1] & 0xFF), (char) (b[o + 2] & 0xFF), (char) (b[o + 3] & 0xFF)});
    }

    private static int u16(byte[] b, int o) {
        return (b[o] & 0xFF) | ((b[o + 1] & 0xFF) << 8);
    }

    private static long u32(byte[] b, int o) {
        return i32(b, o) & 0xFFFFFFFFL;
    }

    private static int i32(byte[] b, int o) {
        return (b[o] & 0xFF) | ((b[o + 1] & 0xFF) << 8) | ((b[o + 2] & 0xFF) << 16) | ((b[o + 3] & 0xFF) << 24);
    }
}
