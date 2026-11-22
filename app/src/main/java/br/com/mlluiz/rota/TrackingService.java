package br.com.mlluiz.rota;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.location.*;
import android.os.*;

/**
 * Grava o rastro do itinerário. Usa GPS como fonte principal e a rede (Wi-Fi/celular)
 * como reserva: em galpão, rua estreita ou embaixo de telhado o GPS perde o fix e,
 * sem a rede, o mapa e a sugestão de cliente paravam junto.
 */
public final class TrackingService extends Service implements LocationListener {
    public static volatile boolean running=false;
    public static volatile String status="Gravação parada";
    private Store db; private LocationManager lm; private long trip,segment; private Location last;
    private long gpsFixAt=0,networkFixAt=0;
    @Override public void onCreate(){super.onCreate(); db=new Store(this);lm=(LocationManager)getSystemService(LOCATION_SERVICE);}
    @Override public IBinder onBind(Intent i){return null;}
    @Override public int onStartCommand(Intent i,int flags,int startId){
        if(i==null){stopSelf();return START_NOT_STICKY;}
        if("STOP".equals(i.getAction())){stopSelf();return START_NOT_STICKY;}
        if(running)return START_NOT_STICKY;
        trip=i.getLongExtra("trip",0);
        if(trip==0||db.trip(trip)==null||"done".equals(db.trip(trip).optString("state"))){stopSelf();return START_NOT_STICKY;}
        if(checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED){status="Permita localização precisa";stopSelf();return START_NOT_STICKY;}
        segment=System.currentTimeMillis();
        if(!register()){status="Ative o GPS para gravar";stopSelf();return START_NOT_STICKY;}
        status="Aguardando sinal de GPS";
        db.exec("UPDATE trips SET state='active' WHERE id=?",trip);running=true;
        return START_NOT_STICKY;
    }
    /** Registra GPS e rede; devolve false só quando nenhum provedor está disponível. */
    @SuppressWarnings("MissingPermission") private boolean register(){
        boolean registered=false;
        for(String provider:new String[]{LocationManager.GPS_PROVIDER,LocationManager.NETWORK_PROVIDER,LocationManager.PASSIVE_PROVIDER}){
            try{
                if(!lm.isProviderEnabled(provider)&&!LocationManager.PASSIVE_PROVIDER.equals(provider))continue;
                lm.requestLocationUpdates(provider,5000,LocationManager.PASSIVE_PROVIDER.equals(provider)?0:5,this,Looper.getMainLooper());
                registered=true;
            }catch(SecurityException|IllegalArgumentException ignored){}
        }
        if(last==null){
            try{
                Location known=lm.getLastKnownLocation(LocationManager.GPS_PROVIDER);
                if(known==null)known=lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);
                long now=SystemClock.elapsedRealtimeNanos()/1_000_000;
                if(known!=null&&TrackRules.usable(now,known.getElapsedRealtimeNanos()/1_000_000,known.hasAccuracy()?known.getAccuracy():999)){last=known;
                    db.insert("points",Store.values("trip",trip,"lat",known.getLatitude(),"lon",known.getLongitude(),"time",known.getTime(),"accuracy",known.getAccuracy(),"segment",segment));}
            }catch(SecurityException|IllegalArgumentException ignored){}
        }
        return registered;
    }
    @Override public void onLocationChanged(Location l){
        long now=SystemClock.elapsedRealtimeNanos()/1_000_000;
        boolean gps=TrackRules.fromGps(l.getProvider());
        if(!l.hasAccuracy()||!TrackRules.recordable(gps,now,l.getElapsedRealtimeNanos()/1_000_000,l.getAccuracy()))return;
        if(gps)gpsFixAt=now;else networkFixAt=now;
        if(last!=null){long elapsed=(l.getElapsedRealtimeNanos()-last.getElapsedRealtimeNanos())/1_000_000;
            if(elapsed>120_000){segment=System.currentTimeMillis();last=null;}
            else if(!TrackRules.accept(last.distanceTo(l),elapsed))return;
        }
        db.insert("points",Store.values("trip",trip,"lat",l.getLatitude(),"lon",l.getLongitude(),"time",l.getTime(),"accuracy",l.getAccuracy(),"segment",segment));
        last=l;
        status=(gps?"GPS ativo":"Rede (GPS sem sinal)")+" • precisão de "+Math.round(l.getAccuracy())+" m";
    }
    @Override public void onProviderDisabled(String p){status=TrackRules.fromGps(p)?"GPS desligado • gravando pela rede":"GPS desligado • gravação sem novos pontos";}
    @Override public void onProviderEnabled(String p){if(running)register();status="Aguardando sinal de GPS";}
    @Override public void onStatusChanged(String p,int s,Bundle b){}
    @Override public void onDestroy(){
        try{lm.removeUpdates(this);}catch(Exception ignored){}
        running=false;
        if(trip!=0)db.exec("UPDATE trips SET state='interrupted' WHERE id=? AND state='active'",trip);
        db.close();super.onDestroy();
    }
}
