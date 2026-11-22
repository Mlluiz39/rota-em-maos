package br.com.mlluiz.rota;
import org.json.*;
import org.osmdroid.util.GeoPoint;
import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

final class Router {
    record Route(List<GeoPoint> points,double meters,double seconds){}
    static byte[] readLimited(InputStream in,int limit) throws IOException {
        ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] chunk=new byte[8192];int n;
        while((n=in.read(chunk))!=-1){if(out.size()+n>limit)throw new IOException("Arquivo muito grande");out.write(chunk,0,n);}return out.toByteArray();
    }
    static Route calculate(List<GeoPoint> stops) throws Exception {
        if(stops.size()<2||stops.size()>25)throw new IOException("Selecione de 1 a 24 destinos.");
        StringJoiner coords=new StringJoiner(";");
        for(GeoPoint p:stops)coords.add(p.getLongitude()+","+p.getLatitude());
        URL url=new URL("https://router.project-osrm.org/route/v1/driving/"+coords+"?overview=full&geometries=geojson&steps=false");
        HttpURLConnection c=(HttpURLConnection)url.openConnection();c.setConnectTimeout(15000);c.setReadTimeout(25000);c.setRequestProperty("User-Agent","SaintDeniRotas/0.1 Android personal-use");
        try{
            if(c.getResponseCode()!=200)throw new IOException("Serviço indisponível ("+c.getResponseCode()+"). Tente depois.");
            String body;
            try(InputStream in=c.getInputStream()){body=new String(readLimited(in, 16*1024*1024),StandardCharsets.UTF_8);}
            JSONObject o=new JSONObject(body);
            if(!o.optString("code").equals("Ok"))throw new IOException("Não foi encontrado um caminho para estes pontos.");
            JSONObject r=o.getJSONArray("routes").getJSONObject(0);JSONArray a=r.getJSONObject("geometry").getJSONArray("coordinates");
            List<GeoPoint> pts=new ArrayList<>();for(int i=0;i<a.length();i++){JSONArray p=a.getJSONArray(i);pts.add(new GeoPoint(p.getDouble(1),p.getDouble(0)));}
            return new Route(pts,r.getDouble("distance"),r.getDouble("duration"));
        }finally{c.disconnect();}
    }
}
