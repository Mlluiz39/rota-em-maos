package br.com.mlluiz.rota;

import android.content.SharedPreferences;
import android.location.Location;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import android.util.Base64;

final class OperationSync {
    private OperationSync(){}

    static URL endpoint(String origin) throws Exception {
        URL url=new URL(origin.trim());
        boolean local=url.getProtocol().equals("http")&&url.getHost().equals("localhost");
        if((!local&&!url.getProtocol().equals("https"))||url.getHost().isEmpty()||url.getUserInfo()!=null
                ||url.getQuery()!=null||url.getRef()!=null||!(url.getPath().isEmpty()||url.getPath().equals("/")))
            throw new IllegalArgumentException("Use o endereço HTTPS do servidor ou http://localhost:8765 via USB.");
        return new URL(url,"/api/rota");
    }

    static JSONArray directory(String origin,String token) throws Exception {
        URL url=new URL(endpoint(origin),"/api/clientes");
        HttpURLConnection connection=(HttpURLConnection)url.openConnection();
        try{
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(4000);
            connection.setReadTimeout(5000);
            connection.setRequestProperty("Authorization","Bearer "+token);
            if(connection.getResponseCode()!=200)throw new java.io.IOException("Cadastro indisponível");
            return new JSONArray(ProductCatalog.read(connection.getInputStream()));
        }finally{connection.disconnect();}
    }

    static JSONObject snapshot(Store db,JSONObject trip,Location live) throws Exception {
        long id=trip.getLong("id");
        JSONArray stops=new JSONArray();
        for(JSONObject row:db.rows("SELECT c.name,c.address,c.note AS clientNote,s.client,s.load_confirmed,s.payment_method AS payment,s.status,s.delivered,s.stopped_at AS stopped,s.visit_start AS arrivedAt,s.visit_end AS finishedAt,s.delivery_note AS note,s.missing_items AS missing,s.returned_items AS returned,s.cash_cents AS cash,s.night_trays AS night,"+
            "COALESCE(SUM(CASE WHEN m.container='caixa' AND m.kind='loaded' THEN m.qty END),0) loadedCaixa,"+
            "COALESCE(SUM(CASE WHEN m.container='caixa' AND m.kind='left' THEN m.qty END),0) boxesLeft,"+
            "COALESCE(SUM(CASE WHEN m.container='caixa' AND m.kind='collected' THEN m.qty END),0) boxesBack,"+
            "COALESCE(SUM(CASE WHEN m.container='tela25' AND m.kind='left' THEN m.qty END),0) tray25,"+
            "COALESCE(SUM(CASE WHEN m.container='tela30' AND m.kind='left' THEN m.qty END),0) tray30 "+
            "FROM stops s JOIN clients c ON c.id=s.client LEFT JOIN movements m ON m.trip=s.trip AND m.client=s.client "+
            "WHERE s.trip=? GROUP BY s.id ORDER BY s.position,s.id",String.valueOf(id))){
            if(row.optLong("delivered")>0&&row.optString("status").equals("pending"))row.put("status","done");
            if(row.optInt("load_confirmed")==1)row.put("loadConfirmed",true);
            row.remove("load_confirmed");
            stops.put(row);
        }
        JSONObject data=new JSONObject().put("id",id).put("name",trip.getString("name"))
            .put("state",trip.getString("state")).put("stops",stops)
            .put("started",trip.optLong("started")).put("ended",trip.optLong("ended"));
        var points=db.rows("SELECT lat,lon,time FROM points WHERE trip=? ORDER BY id DESC LIMIT 1",String.valueOf(id));
        JSONObject location=points.isEmpty()?null:points.get(0);
        if(live!=null&&(location==null||live.getTime()>location.optLong("time")))
            location=new JSONObject().put("lat",live.getLatitude()).put("lon",live.getLongitude()).put("time",live.getTime());
        if(location!=null)data.put("location",location);
        return data;
    }

    static void send(Store db,SharedPreferences settings,long liveTrip,Location live) throws Exception {
        URL url=endpoint(settings.getString("origin",""));
        String key=settings.getString("token","");
        long since=settings.getLong("since",System.currentTimeMillis());
        boolean sent=false;
        for(JSONObject trip:db.rows("SELECT id,name,state,started,ended FROM trips WHERE state!='done' OR ended>=? ORDER BY id DESC",String.valueOf(since))){
            long id=trip.getLong("id");
            boolean done="done".equals(trip.getString("state"));
            byte[] payload=snapshot(db,trip,id==liveTrip&&!done?live:null).toString().getBytes(StandardCharsets.UTF_8);
            String fingerprint=Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(payload),Base64.NO_WRAP);
            String ack="sent."+id;
            if(done&&fingerprint.equals(settings.getString(ack,"")))continue;
            post(url,key,payload);
            sent=true;
            if(done&&key.equals(settings.getString("token","")))settings.edit().putString(ack,fingerprint).apply();
        }
        if(!sent)post(new URL(url,"/api/conexao"),key,new byte[0]);
    }

    private static void post(URL url,String key,byte[] payload) throws Exception {
        HttpURLConnection connection=(HttpURLConnection)url.openConnection();
        try{
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(5000);
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setRequestProperty("Authorization","Bearer "+key);
            connection.setRequestProperty("Content-Type","application/json");
            connection.setFixedLengthStreamingMode(payload.length);
            try(OutputStream out=connection.getOutputStream()){out.write(payload);}
            int code=connection.getResponseCode();
            if(code!=204)throw new java.io.IOException("Servidor respondeu HTTP "+code);
        }finally{connection.disconnect();}
    }
}
