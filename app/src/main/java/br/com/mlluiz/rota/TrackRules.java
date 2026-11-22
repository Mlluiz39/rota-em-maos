package br.com.mlluiz.rota;

/** Pure rules, independently testable without a device. */
public final class TrackRules {
    private TrackRules() {}
    public static boolean validCoordinate(double lat, double lon) {
        return Double.isFinite(lat) && Double.isFinite(lon) && Math.abs(lat)<=90 && Math.abs(lon)<=180;
    }
    /** Fix de GPS aceitável para gravar o rastro: até 60 m de precisão e 1 minuto de idade. */
    public static boolean fresh(long now, long fix, float accuracy) {
        return fix>0 && now>=fix && now-fix<=60_000 && accuracy>=0 && accuracy<=60;
    }
    /** Fix utilizável na tela (mapa, sugestão de cliente): aceita rede, com até 500 m e 3 minutos. */
    public static boolean usable(long now, long fix, float accuracy) {
        return fix>0 && now>=fix && now-fix<=180_000 && accuracy>=0 && accuracy<=500;
    }
    /**
     * O que entra no rastro: GPS pela regra estrita; rede só quando está boa (até 100 m),
     * para não sujar o traçado com saltos de antena.
     */
    public static boolean recordable(boolean gps, long now, long fix, float accuracy) {
        if (gps) return fresh(now, fix, accuracy);
        return fix>0 && now>=fix && now-fix<=120_000 && accuracy>=0 && accuracy<=100;
    }
    public static boolean accept(double meters, long elapsedMs) {
        return elapsedMs>0 && (meters>=5 || elapsedMs>=30_000) && meters/(elapsedMs/1000.0)<=65;
    }
    public static boolean fromGps(String provider) {
        return "gps".equals(provider);
    }
}
