package br.com.mlluiz.rota;

import java.util.*;

/**
 * Ordena paradas por distância em linha reta: vizinho mais próximo e depois 2-opt.
 * Sem trânsito, sem horário, sem serviço externo — só as coordenadas já cadastradas.
 * Determinístico: a mesma entrada devolve sempre a mesma ordem.
 */
public final class RoutePlanner {
    private RoutePlanner(){}

    public static final double EARTH_KM=6371.0088;

    /** Distância em km entre dois pontos (Haversine). */
    public static double km(double lat1,double lon1,double lat2,double lon2){
        double dLat=Math.toRadians(lat2-lat1),dLon=Math.toRadians(lon2-lon1);
        double a=Math.sin(dLat/2)*Math.sin(dLat/2)+Math.cos(Math.toRadians(lat1))*Math.cos(Math.toRadians(lat2))*Math.sin(dLon/2)*Math.sin(dLon/2);
        return 2*EARTH_KM*Math.asin(Math.min(1,Math.sqrt(a)));
    }

    /** Comprimento do caminho na ordem dada, começando em start (se houver). */
    public static double length(double[] start,List<double[]> points,int[] order){
        double total=0,lat,lon;
        if(start!=null){lat=start[0];lon=start[1];}else if(order.length>0){lat=points.get(order[0])[0];lon=points.get(order[0])[1];}else return 0;
        for(int index:order){double[] p=points.get(index);total+=km(lat,lon,p[0],p[1]);lat=p[0];lon=p[1];}
        return total;
    }

    /** Ordem de visita. start == null significa começar no primeiro ponto escolhido. */
    public static int[] order(double[] start,List<double[]> points){
        int n=points==null?0:points.size();
        if(n<2)return identity(n);
        int[] best=nearestNeighbour(start,points);
        improve(best,start,points);
        // um segundo ponto de partida barato evita depender só de um canto da lista
        int[] alternative=nearestNeighbour(points.get(best[0]),points);
        improve(alternative,start,points);
        if(length(start,points,alternative)<length(start,points,best)-1e-9)best=alternative;
        return best;
    }

    static int[] identity(int n){int[] out=new int[n];for(int i=0;i<n;i++)out[i]=i;return out;}

    static int[] nearestNeighbour(double[] start,List<double[]> points){
        int n=points.size();
        boolean[] visited=new boolean[n];
        int[] order=new int[n];
        double lat,lon;
        int first=0;
        if(start==null){
            // sem posição conhecida: começa no ponto mais ao norte e depois no mais próximo (estável)
            for(int i=1;i<n;i++)if(points.get(i)[0]>points.get(first)[0]||(points.get(i)[0]==points.get(first)[0]&&i<first))first=i;
            order[0]=first;visited[first]=true;lat=points.get(first)[0];lon=points.get(first)[1];
        }else{lat=start[0];lon=start[1];}
        for(int k=start==null?1:0;k<n;k++){
            int closest=-1;double bestDistance=Double.MAX_VALUE;
            for(int i=0;i<n;i++)if(!visited[i]){
                double d=km(lat,lon,points.get(i)[0],points.get(i)[1]);
                if(d<bestDistance-1e-12||(Math.abs(d-bestDistance)<=1e-12&&closest>=0&&i<closest)){bestDistance=d;closest=i;}
            }
            order[k]=closest;visited[closest]=true;lat=points.get(closest)[0];lon=points.get(closest)[1];
        }
        return order;
    }

    /** 2-opt determinístico: inverte trechos enquanto encurtar o caminho. */
    static void improve(int[] order,double[] start,List<double[]> points){
        boolean changed=true;int guard=0;
        while(changed&&guard++<500){
            changed=false;
            for(int i=0;i<order.length-1;i++)for(int j=i+1;j<order.length;j++){
                double before=segment(start,points,order,i,j)+segment(start,points,order,j,i);
                swap(order,i,j);
                double after=segment(start,points,order,i,j)+segment(start,points,order,j,i);
                if(after<before-1e-9){changed=true;}
                else{swap(order,i,j);}
            }
        }
    }

    private static double segment(double[] start,List<double[]> points,int[] order,int i,int j){
        double[] a=i==0?(start==null?points.get(order[0]):start):points.get(order[i-1]);
        double[] b=j==order.length?null:points.get(order[j]);
        if(b==null)return 0;
        return km(a[0],a[1],b[0],b[1]);
    }

    private static void swap(int[] a,int i,int j){
        while(i<j){int t=a[i];a[i]=a[j];a[j]=t;i++;j--;}
    }
}
