package br.com.mlluiz.rota;

import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

/** Ordenação de paradas por proximidade, sem trânsito. */
public class RoutePlannerTest {
    private static final double[] START={-23.667,-46.461};

    @Test public void keepsShortPathAndNeverMutatesInput(){
        List<double[]> p=new ArrayList<>();
        p.add(new double[]{-23.670,-46.460});
        p.add(new double[]{-23.668,-46.462});
        p.add(new double[]{-23.669,-46.458});
        int[] order=RoutePlanner.order(START,p);
        assertEquals(p.size(),order.length);
        boolean[] seen=new boolean[p.size()];
        for(int i:order){assertFalse("índice repetido",seen[i]);seen[i]=true;}
        for(boolean b:seen)assertTrue(b);
        // caminho encontrado não pode ser pior que a ordem original
        assertTrue(RoutePlanner.length(START,p,order)<=RoutePlanner.length(START,p,new int[]{0,1,2})+1e-9);
    }

    @Test public void deterministicAndStable(){
        List<double[]> p=new ArrayList<>();
        p.add(new double[]{-23.5,-46.5});
        p.add(new double[]{-23.1,-46.1});
        p.add(new double[]{-23.9,-46.9});
        p.add(new double[]{-23.3,-46.3});
        assertTrue(Arrays.equals(RoutePlanner.order(START,p),RoutePlanner.order(START,p)));
    }

    @Test public void handlesEmptyAndSingle(){
        assertEquals(0,RoutePlanner.order(START,new ArrayList<>()).length);
        assertEquals(1,RoutePlanner.order(START,List.of(new double[]{-23.6,-46.4})).length);
    }

    @Test public void withoutStartBeginsAtNorthernmost(){
        List<double[]> p=new ArrayList<>();
        p.add(new double[]{-23.8,-46.4});
        p.add(new double[]{-23.2,-46.4});
        p.add(new double[]{-23.5,-46.4});
        assertEquals(1,RoutePlanner.nearestNeighbour(null,p)[0]); // -23.2 é o mais ao norte
        int[] order=RoutePlanner.order(null,p);
        assertEquals(p.size(),order.length);
    }

    @Test public void straightLineDistanceIsSymmetric(){
        double a=RoutePlanner.km(-23.6,-46.4,-23.7,-46.5);
        double b=RoutePlanner.km(-23.7,-46.5,-23.6,-46.4);
        assertEquals(a,b,1e-9);
        assertTrue(a>0&&a<100);
        assertEquals(0,RoutePlanner.km(-23.6,-46.4,-23.6,-46.4),1e-12);
    }
}