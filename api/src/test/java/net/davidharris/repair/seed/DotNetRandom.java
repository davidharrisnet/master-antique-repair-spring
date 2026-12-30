package net.davidharris.repair.seed;

/**
 * .NET's seeded System.Random (Knuth's subtractive generator, as in the .NET Framework 4.7.2
 * reference source; modern .NET keeps the same algorithm for seeded instances).
 *
 * Why this exists: the legacy seed program draws every "random" choice from new Random(20250917),
 * and its golden numbers (README "Regression seed data") depend on that exact sequence, e.g. the
 * follow-up comment counts. java.util.Random gives a different sequence, so mapping System.Random to
 * it would change the data. This is the framework class ported as-is, not a new abstraction.
 * DotNetRandomTest checks it against values taken from .NET Framework itself.
 */
final class DotNetRandom {
    private static final int MBIG = Integer.MAX_VALUE;
    private static final int MSEED = 161803398;

    private final int[] seedArray = new int[56];
    private int inext;
    private int inextp;

    DotNetRandom(int seed) {
        int subtraction = (seed == Integer.MIN_VALUE) ? Integer.MAX_VALUE : Math.abs(seed);
        int mj = MSEED - subtraction;
        seedArray[55] = mj;
        int mk = 1;
        for (int i = 1; i < 55; i++) {
            int ii = (21 * i) % 55;
            seedArray[ii] = mk;
            mk = mj - mk;
            if (mk < 0) mk += MBIG;
            mj = seedArray[ii];
        }
        for (int k = 1; k < 5; k++) {
            for (int i = 1; i < 56; i++) {
                seedArray[i] -= seedArray[1 + (i + 30) % 55];
                if (seedArray[i] < 0) seedArray[i] += MBIG;
            }
        }
        inext = 0;
        inextp = 21;
    }

    private int internalSample() {
        int locINext = inext;
        int locINextp = inextp;
        if (++locINext >= 56) locINext = 1;
        if (++locINextp >= 56) locINextp = 1;
        int retVal = seedArray[locINext] - seedArray[locINextp];
        if (retVal == MBIG) retVal--;
        if (retVal < 0) retVal += MBIG;
        seedArray[locINext] = retVal;
        inext = locINext;
        inextp = locINextp;
        return retVal;
    }

    private double sample() {
        return internalSample() * (1.0 / MBIG);
    }

    /** System.Random.Next(minValue, maxValue): minValue inclusive, maxValue exclusive. */
    int next(int minValue, int maxValue) {
        if (minValue > maxValue) throw new IllegalArgumentException("minValue > maxValue");
        long range = (long) maxValue - minValue;
        if (range > Integer.MAX_VALUE) {
            // The seed never draws a range this large; the large-range path is left out.
            throw new UnsupportedOperationException("range larger than Int32.MaxValue");
        }
        return (int) (sample() * range) + minValue;
    }
}
