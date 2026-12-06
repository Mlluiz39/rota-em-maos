package br.com.mlluiz.rota;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.location.*;
import android.os.*;

/**
 * Grava o rastro do itinerário em primeiro plano. A notificação mantém o GPS ativo
 * com a tela apagada ou outro aplicativo (Waze, Maps) na frente.
 */
public final class TrackingService extends Service implements LocationListener {
    public static volatile boolean running=false;
    public static volatile String status="Gravação parada";

    private static final String CHANNEL_ID="rastreamento";
    private static final int NOTIFICATION_ID=42;
    public static final String ACTION_STOP="br.com.mlluiz.rota.action.STOP_TRACKING";

    private Store db; private LocationManager lm; private long trip,segment; private Location last;
    private long gpsFixAt=0,networkFixAt=0;

    @Override public void onCreate(){
        super.onCreate();
        db=new Store(this);
        lm=(LocationManager)getSystemService(LOCATION_SERVICE);
        createChannel();
    }

    @Override public IBinder onBind(Intent i){return null;}

    @SuppressLint("MissingPermission")
    @Override public int onStartCommand(Intent i,int flags,int startId){
        if(i!=null&&ACTION_STOP.equals(i.getAction())){
            stopTracking();
            return START_NOT_STICKY;
        }
        if(running){
            try{startForegroundCompat();}catch(Exception ignored){}
            return START_STICKY;
        }
        long requested=i==null?0:i.getLongExtra("trip",0);
        if(requested==0)requested=db.openTrip();
        if(requested==0||db.trip(requested)==null||"done".equals(db.trip(requested).optString("state"))){
            status="Nenhuma rota aberta";
            stopSelf();
            return START_NOT_STICKY;
        }
        trip=requested;
        if(checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED){
            status="Permita localização precisa";
            stopSelf();
            return START_NOT_STICKY;
        }
        try{
            startForegroundCompat();
        }catch(Exception e){
            status="Não foi possível manter o GPS em segundo plano";
            stopSelf();
            return START_NOT_STICKY;
        }
        segment=System.currentTimeMillis();
        if(!register()){
            status="Ative o GPS para gravar";
            stopTracking();
            return START_NOT_STICKY;
        }
        status="Aguardando sinal de GPS";
        db.exec("UPDATE trips SET state='active' WHERE id=?",trip);
        running=true;
        return START_STICKY;
    }

    @Override public void onTaskRemoved(Intent rootIntent){
        // stopWithTask=false: continuar gravando quando o usuário fecha a tela de tarefas.
        super.onTaskRemoved(rootIntent);
    }

    private void createChannel(){
        NotificationChannel channel=new NotificationChannel(CHANNEL_ID,"Rastreamento",NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("Aviso enquanto o GPS registra a rota");
        channel.setShowBadge(false);
        channel.setSound(null,null);
        channel.enableVibration(false);
        NotificationManager manager=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);
        if(manager!=null)manager.createNotificationChannel(channel);
    }

    private Notification notification(){
        Intent open=new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent content=PendingIntent.getActivity(this,0,open,
            PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        Intent stop=new Intent(this,TrackingService.class).setAction(ACTION_STOP);
        PendingIntent stopIntent=PendingIntent.getService(this,1,stop,
            PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder=new Notification.Builder(this,CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("SaintDeni Rotas")
            .setContentText("Registrando sua rota • toque para abrir")
            .setContentIntent(content)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_SERVICE)
            .addAction(android.R.drawable.ic_media_pause,"Pausar",stopIntent);
        if(Build.VERSION.SDK_INT>=31)builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        return builder.build();
    }

    @SuppressLint("MissingPermission")
    private void startForegroundCompat(){
        Notification n=notification();
        if(Build.VERSION.SDK_INT>=29){
            startForeground(NOTIFICATION_ID,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
        }else{
            startForeground(NOTIFICATION_ID,n);
        }
        running=true;
    }

    private void stopTracking(){
        running=false;
        try{lm.removeUpdates(this);}catch(Exception ignored){}
        try{stopForeground(STOP_FOREGROUND_REMOVE);}catch(Exception ignored){}
        stopSelf();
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
        try{stopForeground(STOP_FOREGROUND_REMOVE);}catch(Exception ignored){}
        db.close();
        super.onDestroy();
    }
}
