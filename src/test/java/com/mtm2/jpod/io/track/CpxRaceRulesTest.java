package com.mtm2.jpod.io.track;

import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class CpxRaceRulesTest {

    /**
     * A drag strip as Traxx lays one out (RULE, CPBX, WALL, WPNT, COUR): two checkpoint
     * boxes, one wall of two points and one lead-in course. KPod's test builds the same
     * bytes and expects the same text.
     */
    static byte[] sampleDrag() {
        ByteBuffer b = ByteBuffer.allocate(328).order(ByteOrder.LITTLE_ENDIAN);
        b.put("MCPX".getBytes(StandardCharsets.US_ASCII)).putShort((short) 1).putShort((short) 0)
                .putInt(32).putInt(5);
        int[][] dir = {{112, 32}, {144, 56}, {200, 56}, {256, 56}, {312, 16}};
        String[] ids = {"RULE", "CPBX", "WALL", "WPNT", "COUR"};
        for (int i = 0; i < ids.length; i++) {
            b.position(32 + i * 16);
            b.put(ids[i].getBytes(StandardCharsets.US_ASCII)).putInt(1).putInt(dir[i][0]).putInt(dir[i][1]);
        }
        b.position(112);
        b.putShort((short) 1).putShort((short) 1).putInt(0).putInt(5000).putInt(1000);
        b.position(144);
        b.putInt(2).putShort((short) 24).putShort((short) 0);
        b.putShort((short) 0).put((byte) 1).put((byte) 0).put((byte) 0).put((byte) 1).putShort((short) 16384)
                .putInt(2624).putInt(-128).putInt(0).putInt(0);
        b.putShort((short) 1).put((byte) 4).put((byte) 2).put((byte) 2).put((byte) 0).putShort((short) 0)
                .putInt(-2560).putInt(0).putInt(512).putInt(0);
        b.position(200);
        b.putInt(1).putShort((short) 48).putShort((short) 0);
        b.put("LANE1".getBytes(StandardCharsets.US_ASCII));
        b.position(208 + 32);
        b.putInt(0).putShort((short) 2).put((byte) 1).put((byte) 1).putInt(256).putInt(768);
        b.position(256);
        b.putInt(2).putShort((short) 24).putShort((short) 0);
        b.position(312);
        b.putInt(1).putShort((short) 8).putShort((short) 0);
        b.put((byte) 2).put((byte) 1).put((byte) 0);
        return b.array();
    }

    static final String SAMPLE_TEXT = String.join("\n",
            "MCPX race rules 1.0",
            "",
            "Chunks: 5",
            "  RULE  version 1  offset 112  size 32",
            "  CPBX  version 1  offset 144  size 56",
            "  WALL  version 1  offset 200  size 56",
            "  WPNT  version 1  offset 256  size 56",
            "  COUR  version 1  offset 312  size 16",
            "",
            "Rules",
            "  Mode          1 (new-style drag)",
            "  Laps          1 (one run)",
            "  Time-out      0 ms (laps x 90 s)",
            "  Wall penalty  5000 ms",
            "  Wall re-arm   1000 ms",
            "",
            "Checkpoint boxes: 2",
            "  Box  Slot  Role       Split     Lane  Line  Heading      X ft      Y ft      Z ft",
            "    1     0  pre-stage  none         0  yes      90.0     10.25     -0.50      0.00",
            "    2     1  finish     per lane     2  no        0.0    -10.00      0.00      2.00",
            "",
            "Walls: 1 (2 points)",
            "  Wall  Name                             Points            Side     Closed  Line  Thickness ft  Height ft",
            "     1  LANE1                            0-1 (2)           inside   yes     yes           1.00       3.00",
            "",
            "Lead-in courses: 1",
            "  Course 2, first pass only, then course 0",
            "");

    @Test
    void aDragStripReadsOutItsRulesBoxesWallsAndCourses() {
        byte[] data = sampleDrag();
        assertTrue(CpxRaceRules.isCpx(data));
        assertEquals(SAMPLE_TEXT, CpxRaceRules.describe(data));
    }

    @Test
    void aNewerMajorVersionIsNotRead() {
        byte[] data = sampleDrag();
        data[4] = 2;
        assertEquals("MCPX race rules 2.0\n\nProblems\n  CPX: major version 2 needs a newer reader\n",
                CpxRaceRules.describe(data));
    }

    @Test
    void aChunkOfAnUnknownVersionIsListedAndTheOthersStillRead() {
        byte[] data = sampleDrag();
        data[32 + 2 * 16 + 4] = 2; // WALL version 2
        String text = CpxRaceRules.describe(data);
        assertTrue(text.contains("\nWalls: none\n"), text);
        assertTrue(text.contains("Checkpoint boxes: 2"), text);
        assertTrue(text.endsWith("\nProblems\n  CPX: WALL chunk version 2 is not readable\n"), text);
    }

    @Test
    void aTruncatedFileSaysTheDirectoryDoesNotFit() {
        byte[] data = java.util.Arrays.copyOf(sampleDrag(), 40);
        assertEquals("MCPX race rules 1.0\n\nProblems\n  CPX: the chunk directory does not fit the file\n",
                CpxRaceRules.describe(data));
    }

    @Test
    void somethingElseIsNotAnMcpxFile() {
        assertFalse(CpxRaceRules.isCpx("MVEG".getBytes(StandardCharsets.US_ASCII)));
        assertEquals("Not an MCPX race rules file\n\nProblems\n  CPX: not an MCPX file\n",
                CpxRaceRules.describe(new byte[8]));
    }

    @Test
    void feetAndDegreesRoundTheSameWayOnEitherSideOfZero() {
        assertEquals("0.00", CpxRaceRules.feet(-1));
        assertEquals("-0.01", CpxRaceRules.feet(-2));
        assertEquals("1.00", CpxRaceRules.feet(256));
        assertEquals("357.1", CpxRaceRules.degrees(65000));
        assertEquals("0.0", CpxRaceRules.degrees(65535));
        assertEquals("180.0", CpxRaceRules.degrees(32768));
    }
}
