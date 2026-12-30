package net.davidharris.repair.seed;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.function.IntSupplier;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/**
 * Expected values were taken from .NET Framework 4.x itself (Windows PowerShell 5.1, CLR
 * 4.0.30319.42000), e.g. $r = New-Object System.Random 20250917; 1..30 | % { $r.Next(1,4) }.
 */
class DotNetRandomTest {

    private static int[] draw(int count, IntSupplier next) {
        return IntStream.range(0, count).map(i -> next.getAsInt()).toArray();
    }

    @Test
    void seedProgramSeed_next1to4() {
        DotNetRandom r = new DotNetRandom(20250917);
        assertThat(draw(30, () -> r.next(1, 4))).containsExactly(
            2, 3, 2, 2, 2, 2, 3, 2, 2, 1, 1, 3, 3, 3, 1, 3, 2, 3, 3, 1, 1, 3, 2, 2, 1, 1, 3, 1, 1, 1);
    }

    @Test
    void firstEightCountsGiveTheLegacyGoldenEighteenFollowUps() {
        // The seed draws one Next(1, 4) per customer for the follow-up comment count; README: AddComment 18.
        DotNetRandom r = new DotNetRandom(20250917);
        assertThat(IntStream.of(draw(8, () -> r.next(1, 4))).sum()).isEqualTo(18);
    }

    @Test
    void seedProgramSeed_secondsOfDay() {
        DotNetRandom r = new DotNetRandom(20250917);
        assertThat(draw(30, () -> r.next(0, 86400))).containsExactly(
            34783, 76757, 47276, 54404, 38768, 43934, 77775, 55622, 52630, 12589, 5582, 77530, 83553, 64462, 11857,
            74819, 43375, 78414, 71216, 21612, 5027, 81839, 37082, 37942, 23245, 24797, 73890, 4491, 271, 26584);
    }

    @Test
    void seedProgramSeed_mixedRanges() {
        DotNetRandom r = new DotNetRandom(20250917);
        int[] got = new int[40];
        for (int i = 0; i < 10; i++) {
            got[4 * i] = r.next(0, 7);
            got[4 * i + 1] = r.next(15, 480);
            got[4 * i + 2] = r.next(10, 2880);
            got[4 * i + 3] = r.next(1, 60);
        }
        assertThat(got).containsExactly(
            2, 428, 1580, 38, 3, 251, 2593, 38, 4, 82, 195, 53, 6, 361, 403, 52, 3, 437, 2375, 15,
            0, 455, 1241, 26, 1, 148, 2464, 4, 0, 158, 2854, 9, 2, 63, 2784, 21, 0, 191, 1552, 58);
    }

    @Test
    void otherSeeds_zeroNegativeAndMinValue() {
        DotNetRandom zero = new DotNetRandom(0);
        assertThat(draw(10, () -> zero.next(0, 1000000))).containsExactly(
            726243, 817325, 768022, 558161, 206033, 558884, 906027, 442177, 977549, 273704);
        DotNetRandom negative = new DotNetRandom(-42);
        assertThat(draw(10, () -> negative.next(0, 1000000))).containsExactly(
            668106, 140907, 125518, 522764, 168434, 262592, 724408, 512922, 173651, 761250);
        // Int32.MinValue is replaced by Int32.MaxValue, which equals MBIG, i.e. 0 modulo MBIG: .NET gives seed 0's sequence.
        DotNetRandom min = new DotNetRandom(Integer.MIN_VALUE);
        assertThat(draw(10, () -> min.next(0, 1000000))).containsExactly(
            726243, 817325, 768022, 558161, 206033, 558884, 906027, 442177, 977549, 273704);
    }
}
