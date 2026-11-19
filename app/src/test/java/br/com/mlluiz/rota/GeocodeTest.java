package br.com.mlluiz.rota;

import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

/** Montagem do endereço completo a partir das peças do geocodificador. */
public class GeocodeTest {
    private static Map<String,String> parts(String... kv){
        Map<String,String> m=new LinkedHashMap<>();
        for(int i=0;i<kv.length;i+=2)m.put(kv[i],kv[i+1]);
        return m;
    }

    @Test public void streetNumberDistrictCityAndState(){
        String s=Geocode.format(parts("road","Rua das Flores","house_number","123","suburb","Centro","city","Santo André","state","SP"));
        assertEquals("Rua das Flores, 123 · Centro · Santo André/SP",s);
    }

    @Test public void omitsEmptyPiecesAndRepeatsNothing(){
        assertEquals("Rua das Flores, 123",Geocode.format(parts("road","Rua das Flores","house_number","123")));
        assertEquals("Santo André/SP",Geocode.format(parts("city","Santo André","state","SP")));
        // bairro igual à rua não aparece duas vezes
        assertEquals("Rua das Flores, 123",Geocode.format(parts("road","Rua das Flores","house_number","123","suburb","Rua das Flores")));
        assertEquals("",Geocode.format(parts()));
    }

    @Test public void stateOnlyWhenItIsAcronym(){
        assertEquals("Santo André",Geocode.format(parts("city","Santo André","state","São Paulo")));
    }

    @Test public void trimsPadding(){
        assertEquals("Rua A, 7 · Centro",Geocode.format(parts("road","  Rua A  ","house_number"," 7 ","suburb"," Centro ")));
    }
}