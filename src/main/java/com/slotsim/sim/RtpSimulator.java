package com.slotsim.sim;

import com.slotsim.engine.MathEngine;
import com.slotsim.engine.PaytableLoader;
import com.slotsim.engine.SpinOutcome;
import com.slotsim.engine.SplitMix64;
import java.util.Locale;

/**
 * Runs N spins of the real engine and prints the measured return to player and hit frequency.
 * The README may only quote numbers this command printed.
 *
 * <pre>./mvnw -q compile exec:java -Dexec.args="1000000 42"</pre>
 * Arguments: spins (default 1,000,000), master seed (default 42), bet in minor units (default 100).
 */
public final class RtpSimulator {

    public record Result(long spins, long totalBet, long totalWin, long hits, long maxWin, double stdDevOfReturn) {

        public double rtp() {
            return (double) totalWin / totalBet;
        }

        public double hitFrequency() {
            return (double) hits / spins;
        }

        /** Half-width of a 95% confidence interval on RTP, from the per-spin return variance. */
        public double rtpConfidence95() {
            return 1.96 * stdDevOfReturn / Math.sqrt(spins);
        }
    }

    private RtpSimulator() {
    }

    public static Result run(MathEngine engine, long spins, long masterSeed, long bet) {
        SplitMix64 seeds = new SplitMix64(masterSeed);
        long totalWin = 0;
        long hits = 0;
        long maxWin = 0;
        double mean = 0;
        double m2 = 0;   // Welford's running variance of win/bet
        for (long i = 1; i <= spins; i++) {
            SpinOutcome outcome = engine.spin(seeds.nextLong(), bet);
            long win = outcome.totalWin();
            totalWin += win;
            if (win > 0) {
                hits++;
            }
            maxWin = Math.max(maxWin, win);
            double x = (double) win / bet;
            double delta = x - mean;
            mean += delta / i;
            m2 += delta * (x - mean);
        }
        double variance = spins > 1 ? m2 / (spins - 1) : 0;
        return new Result(spins, bet * spins, totalWin, hits, maxWin, Math.sqrt(variance));
    }

    public static void main(String[] args) {
        long spins = args.length > 0 ? Long.parseLong(args[0]) : 1_000_000L;
        long seed = args.length > 1 ? Long.parseLong(args[1]) : 42L;
        long bet = args.length > 2 ? Long.parseLong(args[2]) : 100L;

        MathEngine engine = new MathEngine(PaytableLoader.fromClasspath("paytable.yml"));
        long started = System.nanoTime();
        Result r = run(engine, spins, seed, bet);
        double seconds = (System.nanoTime() - started) / 1e9;

        System.out.printf(Locale.ROOT, "paytable        %s%n", engine.paytableVersion());
        System.out.printf(Locale.ROOT, "spins           %,d (master seed %d, bet %d)%n", r.spins(), seed, bet);
        System.out.printf(Locale.ROOT, "total bet       %,d%n", r.totalBet());
        System.out.printf(Locale.ROOT, "total win       %,d%n", r.totalWin());
        System.out.printf(Locale.ROOT, "measured RTP    %.4f%% (95%% CI +/- %.4f%%)%n", 100 * r.rtp(), 100 * r.rtpConfidence95());
        System.out.printf(Locale.ROOT, "hit frequency   %.4f%% (1 in %.2f)%n", 100 * r.hitFrequency(), 1 / r.hitFrequency());
        System.out.printf(Locale.ROOT, "max win         %,d (%.0fx bet)%n", r.maxWin(), (double) r.maxWin() / bet);
        System.out.printf(Locale.ROOT, "elapsed         %.1f s%n", seconds);
    }
}
