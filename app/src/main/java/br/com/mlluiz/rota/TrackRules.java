package br.com.mlluiz.rota;

/** Pure rules, independently testable without a device. */
public final class TrackRules {
    private TrackRules() {}
    public static boolean validCoordinate(double lat, double lon) {
        return Double.isFinite(lat) && Double.isFinite(lon) && Math.abs(lat)<=90 && Math.abs(lon)<=180;
    }
    public static boolean fresh(long now, long fix, float accuracy) {
        return fix>0 && now>=fix && now-fix<=60_000 && accuracy>=0 && accuracy<=60;
    }
    public static boolean accept(double meters, long elapsedMs) {
        return elapsedMs>0 && (meters>=5 || elapsedMs>=30_000) && meters/(elapsedMs/1000.0)<=65;
    }
}
