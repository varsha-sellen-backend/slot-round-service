package com.slotsim.engine;

/**
 * SplitMix64 (Steele, Lea, Flood 2014). Chosen because the algorithm is fully specified here, so a stored
 * seed replays identically on any JVM version. Not a certified RNG: this is a simulation.
 */
public final class SplitMix64 {

    private long state;

    public SplitMix64(long seed) {
        this.state = seed;
    }

    public long nextLong() {
        long z = (state += 0x9E3779B97F4A7C15L);
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    /** Uniform int in [0, bound), without modulo bias (rejection sampling). */
    public int nextInt(int bound) {
        if (bound <= 0) {
            throw new IllegalArgumentException("bound must be positive");
        }
        long limit = Long.divideUnsigned(-1L, bound) * bound;
        long r;
        do {
            r = nextLong();
        } while (Long.compareUnsigned(r, limit) >= 0);
        return (int) Long.remainderUnsigned(r, bound);
    }
}
