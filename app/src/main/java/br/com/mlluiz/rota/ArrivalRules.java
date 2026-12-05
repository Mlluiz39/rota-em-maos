package br.com.mlluiz.rota;

/** Regras puras da chegada automática, testáveis sem Android. */
public final class ArrivalRules {
    public static final float MAX_ACCURACY_M = 40f;
    public static final double MAX_RADIUS_M = 50.0;
    public static final float MAX_SPEED_MPS = 1.5f;
    public static final long DWELL_MS = 5_000L;
    public static final double MAX_DRIFT_M = 12.0;
    public static final long COOLDOWN_MS = 10L * 60L * 1_000L;

    private ArrivalRules() {}

    public static boolean usableFix(float accuracy) {
        return accuracy >= 0 && accuracy <= MAX_ACCURACY_M;
    }

    public static boolean withinRadius(double meters) {
        return meters >= 0 && meters <= MAX_RADIUS_M;
    }

    /** Sem velocidade do provedor, usa o deslocamento médio desde a âncora. */
    public static boolean slowEnough(float speedMps, boolean hasSpeed, double movedMeters, long elapsedMs) {
        if (hasSpeed) return speedMps <= MAX_SPEED_MPS;
        if (elapsedMs <= 0) return true;
        return movedMeters / (elapsedMs / 1000.0) <= MAX_SPEED_MPS;
    }

    public static boolean dwelled(long elapsedMs) {
        return elapsedMs >= DWELL_MS;
    }

    public static boolean drifted(double movedMeters) {
        return movedMeters > MAX_DRIFT_M;
    }

    public static boolean cooledDown(long now, long lastPromptAt) {
        return lastPromptAt <= 0 || now < lastPromptAt || now - lastPromptAt >= COOLDOWN_MS;
    }
}
