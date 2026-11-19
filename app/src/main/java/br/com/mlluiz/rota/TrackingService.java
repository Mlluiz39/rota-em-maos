package br.com.mlluiz.rota;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.location.*;
import android.os.*;

public final class TrackingService extends Service implements LocationListener {
    public static volatile boolean running=false;
    public static volatile String status="Gravação parada";
    private Store db; private LocationManager lm; private long trip,segment; private Location last;
    @Override public void onCreate(){super.onCreate(); db=new Store(this);lm=(LocationManager)getSystemService(LOCATION_SERVICE);}
    @Override public IBinder onBind(Intent i){return null;}
    // notificações removidas: serviço agora roda em background\n
    @Override public int onStartCommand(Intent i,int flags,int startId){
        if(i==null){stopSelf();return START_NOT_STICKY;}
        if("STOP".equals(i.getAction())){stopSelf();return START_NOT_STICKY;}
        if(running)return START_NOT_STICKY;
        trip=i.getLongExtra("trip",0);
        if(trip==0||db.trip(trip)==null||"done".equals(db.trip(trip).optString("state"))){stopSelf();return START_NOT_STICKY;}
        if(checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED){status="Permita localização precisa";stopSelf();return START_NOT_STICKY;}
        status="Aguardando sinal de GPS";
        
        try{
            if(!lm.isProviderEnabled(LocationManager.GPS_PROVIDER)){status="Ative o GPS para gravar";stopSelf();return START_NOT_STICKY;}
            segment=System.currentTimeMillis();
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER,5000,0,this,Looper.getMainLooper());
            db.exec("UPDATE trips SET state='active' WHERE id=?",trip);running=true;
        }catch(SecurityException|IllegalArgumentException e){status="Sem acesso ao GPS";stopSelf();}
        return START_NOT_STICKY;
    }
    @Override public void onLocationChanged(Location l){
        long now=SystemClock.elapsedRealtimeNanos()/1_000_000;
        if(!l.hasAccuracy()||!TrackRules.fresh(now,l.getElapsedRealtimeNanos()/1_000_000,l.getAccuracy()))return;
        if(last!=null){long elapsed=(l.getElapsedRealtimeNanos()-last.getElapsedRealtimeNanos())/1_000_000;
            if(elapsed>120_000){segment=System.currentTimeMillis();last=null;}
            else if(!TrackRules.accept(last.distanceTo(l),elapsed))return;
        }
        db.insert("points",Store.values("trip",trip,"lat",l.getLatitude(),"lon",l.getLongitude(),"time",l.getTime(),"accuracy",l.getAccuracy(),"segment",segment));
        last=l;status="GPS ativo • precisão de "+Math.round(l.getAccuracy())+" m";

    }
    @Override public void onProviderDisabled(String p){status="GPS desligado • gravação sem novos pontos";}
    @Override public void onProviderEnabled(String p){status="Aguardando sinal de GPS";}
    @Override public void onStatusChanged(String p,int s,Bundle b){}
    @Override public void onDestroy(){
        lm.removeUpdates(this);running=false;
        if(trip!=0)db.exec("UPDATE trips SET state='interrupted' WHERE id=? AND state='active'",trip);
        db.close();super.onDestroy();
    }
}
