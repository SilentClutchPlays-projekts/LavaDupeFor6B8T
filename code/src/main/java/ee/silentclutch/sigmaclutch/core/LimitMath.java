package ee.silentclutch.sigmaclutch.core;

public final class LimitMath {
    private LimitMath() {}

    public static int allowed(int requested, int... remainingLimits) {
        if (requested <= 0) return 0;
        int result = requested;
        for (int remaining : remainingLimits) result = Math.min(result, Math.max(0, remaining));
        return result;
    }

    public static int clampChance(int chance) {
        return Math.max(0, Math.min(100, chance));
    }
}
