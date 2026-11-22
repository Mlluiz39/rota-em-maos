package br.com.mlluiz.rota;

import android.content.Context;
import android.location.Address;
import android.location.Geocoder;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Endereço completo a partir de latitude e longitude.
 * Primeiro o Geocoder do aparelho; se ele não existir ou não responder, o Nominatim do OpenStreetMap.
 * Sem chave de API. O resultado deve ser guardado no banco: sem internet o endereço continua visível.
 */
public final class Geocode {
    private Geocode(){}
    private static final String USER_AGENT="SaintDeniRotas/0.6 (personal delivery routes)";
    private static final int MAX_BYTES=256*1024;

    public static String reverse(Context context,double lat,double lon){
        String local=system(context,lat,lon);
        return local.isEmpty()?nominatim(lat,lon):local;
    }

    /** Geocoder do Android. Requer rede na maioria dos aparelhos; falha em silêncio. */
    static String system(Context context,double lat,double lon){
        if(context==null||!Geocoder.isPresent())return "";
        try{
            List<Address> found=new Geocoder(context,new Locale("pt","BR")).getFromLocation(lat,lon,1);
            if(found==null||found.isEmpty())return "";
            Map<String,String> parts=new LinkedHashMap<>();
            parts.put("road",clean(found.get(0).getThoroughfare()));
            parts.put("house_number",clean(found.get(0).getSubThoroughfare()));
            parts.put("suburb",clean(found.get(0).getSubLocality()));
            parts.put("city",clean(found.get(0).getLocality()));
            parts.put("state",clean(found.get(0).getAdminArea()));
            return format(parts);
        }catch(Throwable ignored){return "";}
    }

    /** Nominatim (OpenStreetMap). Uma consulta por chamada, com User-Agent próprio. */
    static String nominatim(double lat,double lon){
        HttpURLConnection c=null;
        try{
            URL url=new URL("https://nominatim.openstreetmap.org/reverse?format=jsonv2&addressdetails=1&zoom=18&accept-language=pt-BR&lat="+lat+"&lon="+lon);
            c=(HttpURLConnection)url.openConnection();
            c.setConnectTimeout(15000);c.setReadTimeout(20000);
            c.setRequestProperty("User-Agent",USER_AGENT);
            c.setRequestProperty("Accept-Language","pt-BR");
            if(c.getResponseCode()!=200)return "";
            String body;
            try(InputStream in=c.getInputStream()){body=new String(Router.readLimited(in,MAX_BYTES),StandardCharsets.UTF_8);}
            JSONObject o=new JSONObject(body);
            if(o.isNull("address"))return "";
            JSONObject a=o.getJSONObject("address");
            Map<String,String> parts=new LinkedHashMap<>();
            parts.put("road",clean(a.optString("road")));
            parts.put("house_number",clean(a.optString("house_number")));
            parts.put("suburb",first(a,"suburb","neighbourhood","quarter","city_district"));
            parts.put("city",first(a,"city","town","village","municipality","hamlet"));
            parts.put("state",clean(a.optString("state")));
            return format(parts);
        }catch(Throwable ignored){return "";}
        finally{if(c!=null)c.disconnect();}
    }

    private static String first(JSONObject o,String... keys){
        for(String k:keys){String v=clean(o.optString(k));if(!v.isEmpty())return v;}
        return "";
    }
    private static String clean(String s){return s==null?"":s.trim();}

    /** Monta "Rua, 123 · Centro · Santo André/SP". Peças vazias são omitidas. */
    public static String format(Map<String,String> p){
        String road=p.getOrDefault("road","").trim(),number=p.getOrDefault("house_number","").trim();
        String district=p.getOrDefault("suburb","").trim(),city=p.getOrDefault("city","").trim(),state=p.getOrDefault("state","").trim();
        List<String> parts=new ArrayList<>();
        if(!road.isEmpty())parts.add(number.isEmpty()?road:road+", "+number);
        if(!district.isEmpty()&&!district.equalsIgnoreCase(road))parts.add(district);
        if(!city.isEmpty())parts.add(state.length()==2?city+"/"+state:city);
        return String.join(" · ",parts);
    }
}