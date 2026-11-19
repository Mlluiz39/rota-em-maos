package br.com.mlluiz.rota;

import java.util.*;

/**
 * Tipos de embalagem e a matemática de saldos, cargas e sobras.
 * Telas de 25 e de 30 nunca são somadas juntas. Caixa não vira pão.
 * Puro (sem Android) para poder ser testado direto.
 */
public final class Containers {
    public static final String CAIXA="caixa", TELA25="tela25", TELA30="tela30";
    public static final List<String> ALL=List.of(CAIXA,TELA25,TELA30);
    /** opening = saldo inicial informado; loaded = carregado no veículo; left = deixado no cliente; collected = recolhido; counted = conferência física; adjust = ajuste com motivo. */
    public static final List<String> KINDS=List.of("opening","loaded","left","collected","counted","adjust");
    /** Situação da parada: pending, done, partial, later, closed, failed. */
    public static final List<String> STATUS=List.of("pending","done","partial","later","closed","failed");
    private Containers(){}

    public static boolean known(String container){return ALL.contains(container);}
    public static String label(String container){
        return switch(container){case CAIXA->"Caixas";case TELA25->"Telas de 25 pães";case TELA30->"Telas de 30 pães";default->throw new IllegalArgumentException("Embalagem desconhecida: "+container);};
    }
    public static String shortLabel(String container){
        return switch(container){case CAIXA->"caixas";case TELA25->"telas de 25";case TELA30->"telas de 30";default->throw new IllegalArgumentException("Embalagem desconhecida: "+container);};
    }
    /** Quantos pães cabem em uma embalagem. Caixa não tem conversão configurada: 0, nunca inventada. */
    public static int breadsPer(String container){
        return switch(container){case TELA25->25;case TELA30->30;default->0;};
    }
    public static int breads(String container,int quantity){return breadsPer(container)*Math.max(0,quantity);}
    public static boolean carriesBread(String container){return breadsPer(container)>0;}

    /** Saldo do cliente para um tipo: saldo inicial + deixadas − recolhidas + ajustes. Conferência não entra na conta. */
    public static int balance(int opening,int left,int collected,int adjust){return opening+left-collected+adjust;}
    /** Sobra no veículo: carregado − entregue (nunca negativo). */
    public static int remaining(int loaded,int delivered){return Math.max(0,loaded-delivered);}
    /** Quantidade prevista de pães numa lista de quantidades por embalagem. */
    public static int totalBreads(Map<String,Integer> byContainer){
        int total=0;
        for(Map.Entry<String,Integer> e:byContainer.entrySet())total+=breads(e.getKey(),e.getValue()==null?0:e.getValue());
        return total;
    }
    /** Etiqueta de pães para um tipo, ou vazio para caixas. Ex.: 8 telas de 25 = "200 pães". */
    public static String breadsLabel(String container,int quantity){
        return carriesBread(container)?breads(container,quantity)+" pães":"";
    }
    /** Resumo separado por tipo: "8 telas de 25 (200 pães), 8 telas de 30 (240 pães), 2 caixas". */
    public static String summary(Map<String,Integer> byContainer){
        List<String> parts=new ArrayList<>();
        for(String c:ALL){
            int n=byContainer.getOrDefault(c,0);
            if(n==0)continue;
            parts.add(n+" "+shortLabel(c)+(carriesBread(c)?" ("+breads(c,n)+" pães)":""));
        }
        return parts.isEmpty()?"nada":String.join(", ",parts);
    }
    /** Aviso quando a conferência física diverge do saldo calculado. */
    public static String divergence(String container,int calculated,Integer counted){
        if(counted==null||counted==calculated)return "";
        return label(container)+": o histórico indica "+calculated+" e a conferência contou "+counted
            +(counted<calculated?" (faltam "+(calculated-counted)+")":" (sobram "+(counted-calculated)+")");
    }
    public static void check(String container){
        if(!known(container))throw new IllegalArgumentException("Embalagem desconhecida: "+container);
    }
    public static void checkKind(String kind){
        if(!KINDS.contains(kind))throw new IllegalArgumentException("Movimentação desconhecida: "+kind);
    }
    public static void checkStatus(String status){
        if(!STATUS.contains(status))throw new IllegalArgumentException("Situação desconhecida: "+status);
    }
    public static boolean needsReturn(String status){return status.equals("later")||status.equals("closed")||status.equals("failed")||status.equals("partial");}
    public static String statusLabel(String status){
        return switch(status){case "done"->"Entregue";case "partial"->"Entrega parcial";case "later"->"Voltar depois";case "closed"->"Cliente fechado";case "failed"->"Não realizada";default->"Pendente";};
    }
}
