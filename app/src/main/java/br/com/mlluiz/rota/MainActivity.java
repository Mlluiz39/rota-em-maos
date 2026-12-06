package br.com.mlluiz.rota;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.location.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import org.json.*;
import org.osmdroid.config.Configuration;
import org.osmdroid.tileprovider.tilesource.TileSourceFactory;
import org.osmdroid.util.*;
import org.osmdroid.views.MapView;
import org.osmdroid.views.overlay.*;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;

public final class MainActivity extends Activity implements LocationListener {
    private static final int GREEN=0xff146c60, INK=0xff173932, MUTED=0xff60756e, MAX_BACKUP_BYTES=8*1024*1024;
    private Store db; private LocationManager lm; private Location fix;
    private Location proximityFix;
    private TextView proximityLabel;
    private LinearLayout root,body,nav;private TextView subtitle;private MapView map;private Button gpsButton;
    private long trip;private int tab;private long clientDetail;private boolean resumed=false, busy=false;private long routeGeneration=0,paintedVersion=-1;private final Set<String> prompted=new HashSet<>();
    private long arrivalClient=0,arrivalSince=0,arrivalPromptAt=0,arrivalSuppressedUntil=0;
    private double arrivalAnchorLat=0,arrivalAnchorLon=0;
    private boolean arrivalPromptVisible=false;
    private boolean startAfterPermission=false;
    private View arrivalView;
    private List<GeoPoint> suggested=new ArrayList<>();private String routeSummary="";
    private String invoicePrefill="";private long invoiceClient=0;private java.io.File captureFile=null;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private long nextOperationSync;
    private boolean sendingOperation;
    private final Runnable tick=new Runnable(){public void run(){if(resumed){syncOperation();if(tab==0)tickMap();if(proximityLabel!=null)proximityLabel.setText(proximityCaption());handler.postDelayed(this,5000);}}};
    @Override public void onCreate(Bundle b){
        super.onCreate(b);db=new Store(this);lm=(LocationManager)getSystemService(LOCATION_SERVICE);
        if(!TrackingService.running)db.exec("UPDATE trips SET state='interrupted' WHERE state='active'");
        trip=b!=null?b.getLong("trip",db.openTrip()):db.openTrip();
        clientDetail=b!=null?b.getLong("clientDetail",0):0;
        if(b!=null){double[] lat=b.getDoubleArray("routeLat"),lon=b.getDoubleArray("routeLon");
            if(lat!=null&&lon!=null&&lat.length==lon.length)for(int i=0;i<lat.length;i++)suggested.add(new GeoPoint(lat[i],lon[i]));
            routeSummary=b.getString("routeSummary",routeSummary);}
        Configuration.getInstance().setUserAgentValue("SaintDeniRotas/0.2 (br.com.mlluiz.rota.v2)");
        Configuration.getInstance().setOsmdroidBasePath(new java.io.File(getCacheDir(),"osm"));
        Configuration.getInstance().setOsmdroidTileCache(new java.io.File(getCacheDir(),"osm/tiles"));
        show(b!=null?b.getInt("tab",-1):-1);
    }
    @Override protected void onSaveInstanceState(Bundle out){out.putLong("trip",trip);out.putInt("tab",tab);out.putLong("clientDetail",clientDetail);out.putString("routeSummary",routeSummary);
        double[] lat=new double[suggested.size()],lon=new double[suggested.size()];for(int i=0;i<suggested.size();i++){lat[i]=suggested.get(i).getLatitude();lon[i]=suggested.get(i).getLongitude();}
        out.putDoubleArray("routeLat",lat);out.putDoubleArray("routeLon",lon);super.onSaveInstanceState(out);}
    private int dp(int x){return Math.round(x*getResources().getDisplayMetrics().density);}
    private LinearLayout column(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private TextView text(String s,int size,int color){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);t.setPadding(0,dp(4),0,dp(4));return t;}
    private Button button(String s,Runnable action){Button b=new Button(this);b.setText(s);b.setAllCaps(false);b.setTextColor(GREEN);b.setOnClickListener(v->action.run());return b;}
    private void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    private void error(Exception e){toast("Não foi possível concluir: "+e.getMessage());}
    private String date(long time){return new SimpleDateFormat("dd/MM HH:mm",new Locale("pt","BR")).format(new Date(time));}
    private String time(long time){return new SimpleDateFormat("HH:mm",new Locale("pt","BR")).format(new Date(time));}
    /** Aplica o tamanho de letra escolhido (1,0 / 1,15 / 1,3) a toda a interface. */
    @Override protected void attachBaseContext(Context base){
        super.attachBaseContext(scaled(base));
    }
    private Context scaled(Context base){
        float scale=base.getSharedPreferences("rota",MODE_PRIVATE).getFloat("font_scale",1f);
        if(scale==1f)return base;
        android.content.res.Configuration configuration=new android.content.res.Configuration(base.getResources().getConfiguration());
        configuration.fontScale=scale;
        return base.createConfigurationContext(configuration);
    }
    private float fontScale(){return getSharedPreferences("rota",MODE_PRIVATE).getFloat("font_scale",1f);}
    private void fontSizeDialog(){
        String[] options={"Normal","Grande","Muito grande"};
        float[] values={1f,1.15f,1.3f};
        int current=0;
        for(int i=0;i<values.length;i++)if(Math.abs(values[i]-fontScale())<0.01f)current=i;
        new AlertDialog.Builder(this).setTitle("Tamanho da letra")
            .setSingleChoiceItems(options,current,(d,w)->{
                getSharedPreferences("rota",MODE_PRIVATE).edit().putFloat("font_scale",values[w]).apply();
                d.dismiss();
                recreate();
            })
            .setNegativeButton("Voltar",null).show();
    }
    private boolean precise(){return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED;}
    private void permissions(){
        ArrayList<String> p=new ArrayList<>();p.add(Manifest.permission.ACCESS_COARSE_LOCATION);p.add(Manifest.permission.ACCESS_FINE_LOCATION);
        if(Build.VERSION.SDK_INT>=33)p.add(Manifest.permission.POST_NOTIFICATIONS);
        requestPermissions(p.toArray(new String[0]),5);
    }
    @Override public void onRequestPermissionsResult(int r,String[] p,int[] g){
        super.onRequestPermissionsResult(r,p,g);
        if(precise()){
            listen();
            if(startAfterPermission){startAfterPermission=false;startTracking();}
            else toast("Localização liberada.");
        }else{
            startAfterPermission=false;
            new AlertDialog.Builder(this).setMessage("É necessária a localização precisa para registrar o rastro.").setPositiveButton("Configurações",(d,w)->startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName())))).setNegativeButton("Voltar",null).show();
        }
    }
    @SuppressWarnings("MissingPermission") private void listen(){
        if(!precise())return;
        long interval=editable()?5000:10000;
        requestProvider(LocationManager.GPS_PROVIDER,interval,5);
        requestProvider(LocationManager.NETWORK_PROVIDER,interval,10);
        {
            Location known=null;
            try{known=lm.getLastKnownLocation(LocationManager.GPS_PROVIDER);if(known==null)known=lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);}
            catch(SecurityException|IllegalArgumentException ignored){}
            long now=SystemClock.elapsedRealtimeNanos()/1_000_000;
            if(known!=null&&known.hasAccuracy()&&TrackRules.usable(now,known.getElapsedRealtimeNanos()/1_000_000,known.getAccuracy())){fix=known;acceptProximityFix(known);}
        }
    }
    @SuppressWarnings("MissingPermission") private void requestProvider(String provider,long interval,float distance){
        try{if(lm.isProviderEnabled(provider))lm.requestLocationUpdates(provider,interval,distance,this);}
        catch(SecurityException|IllegalArgumentException ignored){}
    }
    @Override protected void onResume(){super.onResume();resumed=true;listen();if(map!=null)map.onResume();handler.post(tick);}
    @Override protected void onPause(){resumed=false;handler.removeCallbacks(tick);lm.removeUpdates(this);if(map!=null)map.onPause();super.onPause();}
    @Override protected void onDestroy(){handler.removeCallbacksAndMessages(null);worker.execute(db::close);worker.shutdown();if(map!=null)map.onDetach();super.onDestroy();}
    @Override public void onBackPressed(){if(tab<0)super.onBackPressed();else show(-1);}
    @Override public void onLocationChanged(Location l){
        if(!l.hasAccuracy()||!TrackRules.usable(SystemClock.elapsedRealtimeNanos()/1_000_000,l.getElapsedRealtimeNanos()/1_000_000,l.getAccuracy()))return;
        boolean first=fix==null;fix=l;
        acceptProximityFix(l);
        if(tab==0)updateMap(first);
        if(first)return;
        if(factoryPromptIfNear(l))return;
        maybePromptArrival(l);
    }
    @Override public void onProviderEnabled(String p){listen();}
    @Override public void onProviderDisabled(String p){fix=null;toast("GPS desligado. Ative a localização.");}
    @Override public void onStatusChanged(String p,int s,Bundle b){}
    private Location current(){
        if(fix!=null&&TrackRules.usable(SystemClock.elapsedRealtimeNanos()/1_000_000,fix.getElapsedRealtimeNanos()/1_000_000,fix.getAccuracy()))return fix;
        toast("Aguardando uma localização precisa. Ative o GPS e vá a um local aberto.");if(!precise())permissions();return null;
    }
    private GeoPoint point(JSONObject o){return new GeoPoint(o.optDouble("lat"),o.optDouble("lon"));}
    private void show(int which){
        if(which==-1&&!editable()){
            long open=db.openTrip();
            if(trip!=open){trip=open;clearRoute();}
        }
        proximityLabel=null;
        tab=which;gpsButton=null;paintedVersion=-1;arrivalPromptVisible=false;arrivalView=null;
        if(map!=null){map.onPause();map.onDetach();map=null;}
        root=column();root.setBackgroundColor(0xfff4f7f6);root.setPadding(dp(16),dp(8),dp(16),0);
        root.setOnApplyWindowInsetsListener((v,in)->{v.setPadding(dp(16),in.getSystemWindowInsetTop()+dp(8),dp(16),in.getSystemWindowInsetBottom());return in;});
        TextView title=text("SaintDeni Rotas",27,INK);title.setTypeface(null,Typeface.BOLD);root.addView(title);
        subtitle=text("Suas entregas, um caminho de cada vez",13,MUTED);root.addView(subtitle);
        body=column();root.addView(body,new LinearLayout.LayoutParams(-1,0,1));
        nav=new LinearLayout(this);
        String[] labels={"Hoje","Entregas","Mais"};
        int[] tabs={-1,2,8};
        for(int i=0;i<labels.length;i++){final int n=tabs[i];Button b=button(labels[i],()->{if(n==1)clientDetail=0;show(n);});b.setTextSize(15);b.setPadding(0,0,0,0);nav.addView(b,new LinearLayout.LayoutParams(0,dp(60),1));}
        root.addView(nav);setContentView(root);
        if(which==0)mapScreen();else if(which==1)clientsScreen();else if(which==2)planScreen();else if(which==4)notesScreen();else if(which==5)settingsScreen();else if(which==6)loadScreen();else if(which==7)returnsScreen();else if(which==8)moreScreen();else if(which==9)routesScreen();else if(which==10)productsScreen();else if(which==11)helpScreen();else if(which<0)homeScreen();else historyScreen();
    }
    private LinearLayout list(){ScrollView s=new ScrollView(this);LinearLayout l=column();s.addView(l);body.addView(s,new LinearLayout.LayoutParams(-1,0,1));return l;}
    private LinearLayout card(LinearLayout parent){LinearLayout c=column();c.setPadding(dp(12),dp(10),dp(12),dp(10));GradientDrawable bg=new GradientDrawable();bg.setColor(Color.WHITE);bg.setCornerRadius(dp(14));c.setBackground(bg);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(10);parent.addView(c,p);return c;}
    /** Faixa colorida com uma palavra grande, legível de longe. */
    private void statusBand(LinearLayout box,String label,int background){
        TextView band=new TextView(this);
        band.setText(label);
        band.setTextSize(16);
        band.setTypeface(null,Typeface.BOLD);
        band.setTextColor(Color.WHITE);
        band.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable shape=new GradientDrawable();
        shape.setColor(background);
        shape.setCornerRadius(dp(8));
        band.setBackground(shape);
        band.setPadding(dp(12),dp(8),dp(12),dp(8));
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,-2);
        params.bottomMargin=dp(6);
        box.addView(band,params);
    }
    /** Vibração curta e um tique para confirmar sem precisar olhar a tela. */
    private void confirmFeedback(){
        try{
            android.os.Vibrator vibrator=(android.os.Vibrator)getSystemService(VIBRATOR_SERVICE);
            if(vibrator!=null){
                if(android.os.Build.VERSION.SDK_INT>=26)vibrator.vibrate(android.os.VibrationEffect.createOneShot(70,android.os.VibrationEffect.DEFAULT_AMPLITUDE));
                else vibrator.vibrate(70);
            }
        }catch(Exception ignored){}
        try{
            final android.media.ToneGenerator tone=new android.media.ToneGenerator(android.media.AudioManager.STREAM_NOTIFICATION,80);
            tone.startTone(android.media.ToneGenerator.TONE_PROP_ACK,140);
            handler.postDelayed(tone::release,400);
        }catch(Exception ignored){}
    }
    private void row(LinearLayout parent,Button... buttons){LinearLayout l=new LinearLayout(this);for(Button b:buttons){b.setTextSize(12);l.addView(b,new LinearLayout.LayoutParams(0,-2,1));}parent.addView(l);}
    private boolean editable(){JSONObject t=db.trip(trip);return t!=null&&!t.optString("state").equals("done");}
    private boolean ensureTrip(){
        if(editable())return false;
        long open=db.openTrip();
        if(open!=0){trip=open;clearRoute();nextOperationSync=0;return false;}
        trip=db.createTrip("Entregas • "+date(System.currentTimeMillis()));clearRoute();nextOperationSync=0;return true;
    }
    private void clearRoute(){suggested.clear();routeSummary="";routeGeneration++;busy=false;}
    private String stateLabel(String state){return switch(state){case "done"->"Finalizado";case "active"->"Gravando";case "interrupted"->"Pausado / interrompido";default->"Planejado";};}
    private boolean isToday(long t){
        if(t<=0)return false;
        Calendar now=Calendar.getInstance(),then=Calendar.getInstance();then.setTimeInMillis(t);
        return now.get(Calendar.YEAR)==then.get(Calendar.YEAR)&&now.get(Calendar.DAY_OF_YEAR)==then.get(Calendar.DAY_OF_YEAR);
    }
    private void mapOptions(){
        String[] options={"Navegar até o próximo cliente","Minha posição","Cadastrar cliente aqui","Finalizar a saída","Ver clientes","Ver histórico"};
        new AlertDialog.Builder(this).setItems(options,(d,w)->{switch(w){
            case 0->navigateNext();
            case 1->{Location l=current();if(l!=null&&map!=null)map.getController().animateTo(new GeoPoint(l.getLatitude(),l.getLongitude()));}
            case 2->{Location l=current();if(l!=null)clientDialog(null,new GeoPoint(l.getLatitude(),l.getLongitude()));}
            case 3->finishTrip();
            case 4->show(1);
            default->show(3);
        }}).show();
    }
    /** Inicia o serviço de GPS e mantém o mapa aberto. */
    private void startTracking(){
        if(TrackingService.running)return;
        if(!precise()){
            startAfterPermission=true;
            permissions();
            return;
        }
        if(!lm.isProviderEnabled(LocationManager.GPS_PROVIDER)){
            startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS));
            return;
        }
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},6);
        boolean created=ensureTrip();
        try{
            Intent service=new Intent(this,TrackingService.class).putExtra("trip",trip);
            if(Build.VERSION.SDK_INT>=26)startForegroundService(service);else startService(service);
            handler.postDelayed(()->{if(tab==0)show(0);},500);
            if(created)editTripName();
        }catch(RuntimeException e){error(e);}
    }
    private void mapScreen(){
        JSONObject t=db.trip(trip);body.addView(text(t==null?"Pronto para a primeira entrega":t.optString("name"),17,INK));
        map=new MapView(this);map.setTileSource(TileSourceFactory.MAPNIK);map.setMultiTouchControls(true);map.getController().setZoom(16.0);map.getController().setCenter(new GeoPoint(-23.667,-46.461));
        LinearLayout controls=column();
        TextView credit=text("© OpenStreetMap contributors",11,MUTED);credit.setOnClickListener(v->startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://www.openstreetmap.org/copyright"))));controls.addView(credit);
        controls.addView(text("● Azul: sugerido    ● Verde: percorrido",12,MUTED));
        gpsButton=button(TrackingService.running?"Pausar GPS":"Iniciar / retomar",()->{
            if(TrackingService.running){stopService(new Intent(this,TrackingService.class));handler.postDelayed(()->show(0),300);return;}
            startTracking();
        });
        Button arrived=button("Cheguei",this::arrived);arrived.setTextSize(20);controls.addView(arrived,new LinearLayout.LayoutParams(-1,dp(64)));
        row(controls,gpsButton,button("Mais",()->mapOptions()));
        boolean landscape=getResources().getConfiguration().orientation==android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        if(landscape){
            LinearLayout area=column();area.setOrientation(LinearLayout.HORIZONTAL);
            body.addView(area,new LinearLayout.LayoutParams(-1,0,1));
            area.addView(map,new LinearLayout.LayoutParams(0,-1,1));
            ScrollView panel=new ScrollView(this);panel.addView(controls);
            area.addView(panel,new LinearLayout.LayoutParams(Math.min(dp(320),getResources().getDisplayMetrics().widthPixels/2),-1));
        }else{
            body.addView(map,new LinearLayout.LayoutParams(-1,0,1));
            body.addView(controls);
        }
        updateMap(true);if(resumed)map.onResume();
    }
    private void finishTrip(){
        if(!editable()){toast("Não há percurso aberto.");return;}
        JSONObject t=db.trip(trip);
        long tripIdToFinish=trip;
        new AlertDialog.Builder(this).setTitle("Finalizar “"+t.optString("name")+"”?").setMessage(tripSummary(trip)+"\n\nAs paradas pendentes continuarão visíveis no histórico.")
            .setPositiveButton("Finalizar",(d,w)->{
                stopService(new Intent(this,TrackingService.class));
                db.exec("UPDATE trips SET state='done',ended=? WHERE id=?",System.currentTimeMillis(),tripIdToFinish);
                nextOperationSync=0;
                resetArrivalCandidate();arrivalPromptAt=0;arrivalSuppressedUntil=0;
                show(3);
                listen();
                askShareAndNextTrip(tripIdToFinish);
            })
            .setNegativeButton("Voltar",null).show();
    }
    private void finishDriverTrip(){
        if(!editable())return;
        long id=trip;
        long cash=0;
        int delivered=0,pending=0;
        List<String> returns=new ArrayList<>();
        for(JSONObject stop:db.stops(id)){
            cash+=stop.optLong("cash_cents");
            String status=stop.optString("status","pending");
            if(stop.optLong("delivered")>0&&!"partial".equals(status))delivered++;
            if("pending".equals(status)&&stop.optLong("delivered")==0)pending++;
            if(Containers.needsReturn(status))returns.add(stop.optString("name"));
        }
        String summary="Dinheiro recebido: "+InvoiceParser.money(cash)+"\nEntregas concluídas: "+delivered
            +"\nParadas pendentes: "+pending+"\nRetornos: "+returns.size()
            +(returns.isEmpty()?"":"\n• "+String.join("\n• ",returns));
        new AlertDialog.Builder(this).setTitle("Finalizar rota?").setMessage(summary)
            .setPositiveButton("Finalizar",(d,w)->{
                stopService(new Intent(this,TrackingService.class));
                db.exec("UPDATE trips SET state='done',ended=? WHERE id=?",System.currentTimeMillis(),id);
                trip=db.openTrip();
                clearRoute();
                nextOperationSync=0;
                resetArrivalCandidate();arrivalPromptAt=0;arrivalSuppressedUntil=0;
                show(-1);listen();
                toast("Rota finalizada. Resumo disponível no histórico.");
            }).setNegativeButton("Continuar rota",null).show();
    }
    private void askShareAndNextTrip(long tripId){
        List<JSONObject> stops=db.stops(tripId);
        new AlertDialog.Builder(this).setTitle("Percurso finalizado!")
            .setMessage("Exportar no formato consolidado?")
            .setItems(new String[]{"Relatório do dia • todas as saídas (PDF)","Somente esta saída (PDF)"},(d,w)->{if(w==0)shareDayPdf(this::askNextTrip);else shareDeliveryPdf(stops,false,this::askNextTrip);})
            .setNegativeButton("Agora não",(d,w)->askNextTrip()).show();
    }
    private void askNextTrip(){
        List<JSONObject> routes=db.routes();
        String[] labels=new String[routes.size()+1];labels[0]="Criar uma rota nova (em branco)";
        for(int i=0;i<routes.size();i++)labels[i+1]="Rota habitual: "+routes.get(i).optString("name")+" • "+routes.get(i).optLong("clients")+" clientes";
        new AlertDialog.Builder(this).setTitle("Percurso finalizado").setMessage("Quer iniciar o próximo itinerário agora?")
            .setItems(labels,(d,w)->{if(w==0)newTrip();else startFromRoute(routes.get(w-1));}).setNegativeButton("Agora não",null).show();
    }
    private void newTrip(){
        if(db.openTrip()!=0){toast("Finalize o percurso aberto antes de criar outro.");return;}
        trip=db.createTrip("Entregas • "+date(System.currentTimeMillis()));clientDetail=0;clearRoute();nextOperationSync=0;show(2);editTripName();
    }
    private void routePicker(){
        if(db.openTrip()!=0){toast("Finalize a rota atual antes de iniciar outra.");return;}
        List<JSONObject> routes=db.routes();
        if(routes.isEmpty()){toast("Nenhuma rota habitual salva. Finalize um itinerário e use Salvar como rota habitual.");return;}
        LinearLayout box=column();box.setPadding(dp(20),dp(8),dp(20),dp(8));
        box.addView(text("Toque em uma rota para começar.",13,MUTED));
        final AlertDialog[] ref=new AlertDialog[1];
        for(JSONObject route:routes){
            long clients=route.optLong("clients");
            String label="Iniciar "+route.optString("name")+" • "+(clients==1?"1 cliente":clients+" clientes");
            Button go=button(label,()->{
                if(ref[0]!=null)ref[0].dismiss();
                startFromRoute(route);
            });
            go.setTextSize(18);
            if(clients==0){go.setEnabled(false);go.setText(route.optString("name")+" • sem clientes");}
            box.addView(go);
        }
        ScrollView scroll=new ScrollView(this);scroll.addView(box);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Iniciar rota").setView(scroll).setNegativeButton("Cancelar",null).create();
        ref[0]=dialog;dialog.show();
    }
    private void startFromRoute(JSONObject route){
        if(route.optLong("clients")==0){toast("Esta rota habitual ainda não tem clientes.");return;}
        try{
            if(db.openTrip()!=0){toast("Finalize o percurso aberto antes de iniciar outro.");return;}
            String name=route.optString("name");
            trip=db.startTripFromRoute(route.optLong("id"),name,false);
            clientDetail=0;clearRoute();nextOperationSync=0;

            resetArrivalCandidate();arrivalPromptAt=0;arrivalSuppressedUntil=0;
            show(0);
            listen();
            startTracking();
        }catch(Exception e){error(e);}
    }
    private void saveAsRoute(long id){
        if(db.stops(id).isEmpty()){toast("Este itinerário não tem clientes para salvar.");return;}
        JSONObject t=db.trip(id);EditText name=new EditText(this);name.setText(t==null?"":t.optString("name"));
        new AlertDialog.Builder(this).setTitle("Salvar como rota habitual")
            .setMessage("A rota habitual guarda clientes, sequência e pedidos. Pagamentos, recolhimentos e observações de visitas anteriores não são copiados.")
            .setView(name).setPositiveButton("Salvar",(d,w)->{try{String chosen=name.getText().toString().trim();db.saveTripAsRoute(id,chosen.isEmpty()?"Rota habitual":chosen);toast("Rota habitual salva. Ajuste as quantidades na Carga do dia.");}catch(Exception e){error(e);}}).setNegativeButton("Cancelar",null).show();
    }
    private String tripSummary(long id){
        List<JSONObject> stops=db.stops(id);
        long cash=0;
        for(JSONObject stop:stops)cash+=stop.optLong("cash_cents");
        int done=0,partial=0,returning=0;
        for(JSONObject s:stops){String st=s.optString("status").isEmpty()?"pending":s.optString("status");if(st.equals("done"))done++;else if(st.equals("partial"))partial++;if(Containers.needsReturn(st))returning++;}
        Map<String,Integer> loaded=new HashMap<>(),delivered=new HashMap<>(),collected=new HashMap<>();
        for(JSONObject m:db.tripTotals(id)){String k=m.optString("container");loaded.put(k,(int)m.optLong("loaded"));delivered.put(k,(int)m.optLong("delivered"));collected.put(k,(int)m.optLong("collected"));}
        Map<String,Integer> left=new HashMap<>();
        for(String k:Containers.ALL)left.put(k,Containers.remaining(loaded.getOrDefault(k,0),delivered.getOrDefault(k,0)));
        return "Clientes: "+stops.size()+" • entregues "+done+(partial>0?" • parciais "+partial:"")+" • pendentes "+(stops.size()-done-partial)+(returning>0?" • retornos "+returning:"")
            +"\nDinheiro recebido: "+InvoiceParser.money(cash)
            +"\nNotas fiscais deixadas: "+db.invoiceCount(id)
            +"\nCarregado: "+Containers.summary(loaded)
            +"\nEntregue: "+Containers.summary(delivered)
            +"\nRecolhido: "+Containers.summary(collected)
            +"\nSobras no veículo: "+Containers.summary(left)
            +"\nPães entregues: "+Containers.totalBreads(delivered)+" (só telas contam pães; caixas não são convertidas)";
    }
    private static Map<String,Integer> map(Object... kv){
        Map<String,Integer> m=new HashMap<>();
        for(int i=0;i<kv.length;i+=2)m.put((String)kv[i],((Number)kv[i+1]).intValue());
        return m;
    }
    private static int value(String s){try{return Math.max(0,Integer.parseInt(s.trim()));}catch(NumberFormatException e){return 0;}}
    private EditText counterRow(LinearLayout parent,String label,int[] values,int index){
        LinearLayout r=new LinearLayout(this);r.setOrientation(LinearLayout.HORIZONTAL);r.setGravity(Gravity.CENTER_VERTICAL);
        TextView name=text(label,15,INK);name.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1.4f));r.addView(name);
        Button minus=button("−",()->{}),plus=button("+",()->{});EditText field=new EditText(this);
        field.setText(String.valueOf(values[index]));field.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);field.setGravity(Gravity.CENTER);
        field.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){}
            public void afterTextChanged(android.text.Editable e){values[index]=value(e.toString());}
        });
        minus.setOnClickListener(v->{values[index]=Math.max(0,values[index]-1);field.setText(String.valueOf(values[index]));});
        plus.setOnClickListener(v->{values[index]=values[index]+1;field.setText(String.valueOf(values[index]));});
        for(View v:new View[]{minus,field,plus})v.setLayoutParams(new LinearLayout.LayoutParams(0,-2,0.55f));
        r.addView(minus);r.addView(field);r.addView(plus);parent.addView(r);return field;
    }
    private String balanceSummary(long client){
        List<String> parts=new ArrayList<>();
        for(JSONObject b:db.balances(client)){String k=b.optString("container");parts.add(Containers.shortLabel(k)+": "+(b.optBoolean("known")?String.valueOf(b.optInt("balance")):"a conferir")+(b.has("counted")?" (conferido "+b.optLong("counted")+")":""));}
        return String.join(" • ",parts);
    }
    private void loadScreen(){
        LinearLayout l=list();
        if(!editable()){l.addView(text("Nenhum itinerário aberto. Inicie uma rota para preparar a carga do veículo.",18,INK));l.addView(button("+ Nova rota",this::newTrip));l.addView(button("Iniciar rota habitual",this::routePicker));return;}
        JSONObject t=db.trip(trip);long routeId=t==null?0:t.optLong("route");
        l.addView(text("Carga do dia • "+t.optString("name"),18,INK));
        l.addView(text("Ajuste o que você colocou no veículo. Isso não muda o pedido habitual da rota.",13,MUTED));
        Map<Long,int[]> predictedAll=new HashMap<>();
        if(routeId>0)for(JSONObject rc:db.routeClients(routeId))predictedAll.put(rc.optLong("client"),new int[]{rc.optInt("caixa"),rc.optInt("tela25"),rc.optInt("tela30")});
        Map<Long,int[]> loaded=new HashMap<>();
        for(JSONObject m:db.tripLoad(trip)){int i=Containers.ALL.indexOf(m.optString("container"));if(i>=0)loaded.computeIfAbsent(m.optLong("client"),k->new int[3])[i]=(int)m.optLong("loaded");}
        for(JSONObject s:db.stops(trip)){
            long c=s.optLong("client");int[] predicted=predictedAll.getOrDefault(c,new int[3]);
            int[] plan=loaded.containsKey(c)?loaded.get(c):predicted.clone();
            LinearLayout box=card(l);
            box.addView(text(s.optString("name"),17,INK));
            box.addView(text("Previsto: "+Containers.summary(map("caixa",predicted[0],"tela25",predicted[1],"tela30",predicted[2])),14,MUTED));
            for(int i=0;i<3;i++)counterRow(box,Containers.label(Containers.ALL.get(i)),plan,i);
            box.addView(text("Carregado: "+Containers.summary(map("caixa",plan[0],"tela25",plan[1],"tela30",plan[2])),13,MUTED));
            row(box,button("Carregado",()->{try{db.saveLoad(trip,c,plan[0],plan[1],plan[2]);show(6);toast("Carga de "+s.optString("name")+" registrada.");}catch(Exception e){error(e);}}),button("Atender",()->stopDetailsDialog(s)));
        }
        Map<String,Integer> totals=new HashMap<>();
        for(JSONObject m:db.tripTotals(trip))totals.put(m.optString("container"),(int)m.optLong("loaded"));
        LinearLayout res=card(l);
        res.addView(text("Carga total no veículo",18,INK));
        for(String k:Containers.ALL){int n=totals.getOrDefault(k,0);res.addView(text(Containers.label(k)+": "+n+(Containers.carriesBread(k)?" = "+Containers.breads(k,n)+" pães":""),15,INK));}
        res.addView(text("Pães somados apenas em telas: "+Containers.totalBreads(totals)+". Caixas não entram nessa conta.",14,MUTED));
        l.addView(button("Marcar tudo como carregado",()->{try{for(JSONObject s:db.stops(trip)){long c=s.optLong("client");int[] p=loaded.containsKey(c)?loaded.get(c):predictedAll.getOrDefault(c,new int[3]);db.saveLoad(trip,c,p[0],p[1],p[2]);}show(6);toast("Carga registrada conforme o previsto de cada cliente.");}catch(Exception e){error(e);}}));
    }
    private void returnsScreen(){
        LinearLayout l=list();
        List<JSONObject> pending=db.returns();
        if(pending.isEmpty()){l.addView(text("Nenhum cliente precisando de retorno. Cliente fechado, entrega parcial, voltar depois e não realizada aparecem aqui.",17,MUTED));return;}
        l.addView(text("Clientes que precisam de retorno",18,INK));
        l.addView(text("Ao retornar, o que já foi entregue ou recolhido é mantido: registre apenas as movimentações novas.",13,MUTED));
        for(JSONObject s:pending){LinearLayout box=card(l);
            box.addView(text(s.optString("client_name"),17,INK));
            box.addView(text(Containers.statusLabel(s.optString("status"))+" • "+s.optString("trip_name")+" • "+date(s.optLong("started")),13,MUTED));
            if(!s.optString("delivery_note").isEmpty())box.addView(text(s.optString("delivery_note"),14,INK));
            row(box,button("Ver ficha",()->{clientDetail=s.optLong("client");show(1);}),button("Abrir itinerário",()->{trip=s.optLong("trip");clearRoute();show(2);}));
        }
    }
    private void situationDialog(JSONObject s){
        long client=s.optLong("client")>0?s.optLong("client"):s.optLong("id");
        String[] options={"Cliente fechado","Voltar depois","Outro motivo"};
        new AlertDialog.Builder(this).setTitle("Não consegui entregar").setItems(options,(d,w)->{
            try{db.setStopStatus(trip,client,w==0?"closed":w==1?"later":"failed","");show(-1);toast("Registrado: "+options[w]+". Este cliente aparece em Retornos.");}catch(Exception e){error(e);}
        }).setNegativeButton("Cancelar",null)
            .setNeutralButton("Observação",(d,w)->situationNoteDialog(s)).show();
    }
    private void situationNoteDialog(JSONObject s){
        EditText note=new EditText(this);note.setHint("Por que não entregou? Ex.: estava fechado, faltou pão, voltarei às 15h");
        note.setMinLines(3);note.setMaxLines(5);note.setGravity(Gravity.TOP);
        note.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE|android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        note.setText(s.optString("delivery_note"));
        LinearLayout box=column();box.setPadding(dp(20),dp(8),dp(20),dp(8));box.addView(note);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Observação desta visita").setView(box)
            .setPositiveButton("Salvar",null).setNegativeButton("Cancelar",null).create();dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            try{db.saveStopDetails(s.optLong("id"),note.getText().toString(),s.optString("payment_method"),s.optLong("paid_at")>0);dialog.dismiss();show(2);toast("Observação salva.");}catch(Exception e){error(e);}
        });
    }
    private void countDialog(long client){
        LinearLayout box=column();box.setPadding(dp(20),dp(8),dp(20),dp(8));
        box.addView(text("Conferir saldo no cliente",18,INK));
        box.addView(text("Informe a quantidade física que você contou. O ajuste fica registrado com data e motivo, sem apagar o histórico.",13,MUTED));
        int[] values=new int[3];
        for(JSONObject b:db.balances(client)){int i=Containers.ALL.indexOf(b.optString("container"));if(i>=0)values[i]=b.optBoolean("known")?b.optInt("balance"):0;}
        for(int i=0;i<3;i++)counterRow(box,Containers.label(Containers.ALL.get(i)),values,i);
        EditText reason=new EditText(this);reason.setHint("Motivo ou observação da conferência");box.addView(reason);
        ScrollView scroll=new ScrollView(this);scroll.addView(box);
        AlertDialog d=new AlertDialog.Builder(this).setTitle("Conferir saldo").setView(scroll).setPositiveButton("Salvar conferência",null).setNegativeButton("Cancelar",null).create();d.show();
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{try{List<String> notes=new ArrayList<>();
            for(int i=0;i<3;i++){String div=db.confirmCount(client,Containers.ALL.get(i),values[i],reason.getText().toString());if(!div.isEmpty())notes.add(div);}
            d.dismiss();show(tab);toast(notes.isEmpty()?"Conferência salva: o histórico já batia com a contagem.":"Divergência registrada • "+String.join(" | ",notes));}catch(Exception e){error(e);}});
    }
    private void openingDialog(long client){
        LinearLayout box=column();box.setPadding(dp(20),dp(8),dp(20),dp(8));
        box.addView(text("Saldo inicial conhecido",18,INK));
        box.addView(text("Use quando você sabe quanto ficou no cliente, inclusive zero. Quantidade desconhecida não é zero: deixe como está e use Conferir saldo na visita.",13,MUTED));
        int[] values=new int[3];
        for(int i=0;i<3;i++)counterRow(box,Containers.label(Containers.ALL.get(i)),values,i);
        ScrollView scroll=new ScrollView(this);scroll.addView(box);
        AlertDialog d=new AlertDialog.Builder(this).setTitle("Saldo inicial").setView(scroll).setPositiveButton("Salvar",null).setNegativeButton("Cancelar",null).create();d.show();
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{try{for(int i=0;i<3;i++)db.setOpening(client,Containers.ALL.get(i),values[i],"Saldo inicial informado");d.dismiss();show(tab);toast("Saldo inicial registrado.");}catch(Exception e){error(e);}});
    }
    private void daySummary(){
        Calendar c=Calendar.getInstance();c.set(Calendar.HOUR_OF_DAY,0);c.set(Calendar.MINUTE,0);c.set(Calendar.SECOND,0);c.set(Calendar.MILLISECOND,0);
        long start=c.getTimeInMillis();
        List<JSONObject> trips=db.rows("SELECT * FROM trips WHERE started>=? ORDER BY id",""+start);
        Map<String,Integer> loaded=new HashMap<>(),delivered=new HashMap<>(),collected=new HashMap<>();
        for(JSONObject m:db.totalsSince(start)){String k=m.optString("container");loaded.put(k,(int)m.optLong("loaded"));delivered.put(k,(int)m.optLong("delivered"));collected.put(k,(int)m.optLong("collected"));}
        Map<String,Integer> left=new HashMap<>();
        for(String k:Containers.ALL)left.put(k,Containers.remaining(loaded.getOrDefault(k,0),delivered.getOrDefault(k,0)));
        int done=0,ret=0,invoices=0;
        for(JSONObject t:trips){long id=t.optLong("id");invoices+=db.invoiceCount(id);for(JSONObject s:db.stops(id)){String st=s.optString("status").isEmpty()?"pending":s.optString("status");if(st.equals("done"))done++;if(Containers.needsReturn(st))ret++;}}
        String message="Itinerários de hoje: "+trips.size()
            +"\nParadas entregues: "+done+" • precisando de retorno: "+ret+" • notas fiscais deixadas: "+invoices
            +"\nCarregado: "+Containers.summary(loaded)
            +"\nEntregue: "+Containers.summary(delivered)
            +"\nRecolhido: "+Containers.summary(collected)
            +"\nSobras no veículo: "+Containers.summary(left);
        new AlertDialog.Builder(this).setTitle("Resumo do dia").setMessage(message).setPositiveButton("Fechar",null).show();
    }
    private void line(List<GeoPoint> pts,int color){if(pts.size()<2)return;Polyline l=new Polyline(map);l.setPoints(pts);l.getOutlinePaint().setColor(color);l.getOutlinePaint().setStrokeWidth(dp(4));map.getOverlays().add(l);}
    private void fitMap(List<GeoPoint> all){
        MapView view=map;if(view==null||all.size()<2)return;
        view.postDelayed(()->{
            if(view!=map||view.getWidth()<=0||view.getHeight()<=0)return;
            int border=dp(16);if(view.getWidth()<=2*border||view.getHeight()<=2*border)return;
            view.zoomToBoundingBox(BoundingBox.fromGeoPoints(all),false,border,18.0,null);
        },150);
    }
    private void updateMap(boolean center){
        if(map==null)return;map.getOverlays().clear();line(suggested,0xff2979e8);
        List<JSONObject> points=db.rows("SELECT * FROM points WHERE trip=? ORDER BY id",""+trip);List<GeoPoint> segment=new ArrayList<>();long seg=-1;
        for(JSONObject p:points){if(p.optLong("segment")!=seg){line(segment,GREEN);segment=new ArrayList<>();seg=p.optLong("segment");}segment.add(point(p));}line(segment,GREEN);
        List<JSONObject> stops=db.stops(trip);for(int i=0;i<stops.size();i++){JSONObject s=stops.get(i);Marker m=new Marker(map);m.setPosition(point(s));m.setTitle((i+1)+". "+s.optString("name"));m.setSnippet(s.optLong("delivered")>0?"Entregue "+date(s.optLong("delivered")):"Pendente • "+s.optString("note"));m.setAnchor(Marker.ANCHOR_CENTER,Marker.ANCHOR_BOTTOM);map.getOverlays().add(m);}
        if(fix!=null){Marker m=new Marker(map);m.setPosition(new GeoPoint(fix.getLatitude(),fix.getLongitude()));m.setTitle("Você • precisão "+Math.round(fix.getAccuracy())+" m");map.getOverlays().add(m);}
        int delivered=0;for(JSONObject s:stops)if(s.optLong("delivered")>0)delivered++;
        paintedVersion=version(points.size(),stops.size(),delivered);
        updateStatus(points.size());
        if(center){List<GeoPoint> all=new ArrayList<>(suggested);for(JSONObject p:points)all.add(point(p));for(JSONObject s:stops)all.add(point(s));
            if(all.size()>1)fitMap(all);
            else if(!all.isEmpty())map.getController().setCenter(all.get(0));else if(fix!=null)map.getController().setCenter(new GeoPoint(fix.getLatitude(),fix.getLongitude()));}
        map.invalidate();
    }
    private static long version(int points,int stops,int delivered){return points*100000L+stops*1000L+delivered;}
    private void tickMap(){
        long[] s=db.mapStats(trip);long v=version((int)s[0],(int)s[1],(int)s[2]);
        if(v!=paintedVersion){paintedVersion=v;updateMap(false);}else updateStatus((int)s[0]);
    }
    private void updateStatus(int points){
        if(gpsButton!=null){String gps=TrackingService.running?"Pausar GPS":"Iniciar / retomar";if(!gps.contentEquals(gpsButton.getText()))gpsButton.setText(gps);}
        subtitle.setText((TrackingService.running?TrackingService.status:"GPS pausado • "+points+" pontos salvos")+(routeSummary.isEmpty()?"":"\n"+routeSummary));
    }
    private void homeScreen(){
        updateProximityOrder();
        LinearLayout l=list();
        JSONObject t=db.trip(trip);
        boolean open=t!=null&&!t.optString("state").equals("done");
        l.addView(text(open?t.optString("name"):"Rota de hoje",20,INK));
        if(open){
            int[] p=progress(trip);
            l.addView(text(p[0]+" de "+p[1]+" paradas registradas",15,MUTED));
            JSONObject next=nextDriverStop();
            LinearLayout nextCard=card(l);
            if(next==null){
                nextCard.addView(text("Todas as paradas foram registradas",18,INK));
            }else{
                proximityLabel=text(proximityCaption(),14,MUTED);
                nextCard.addView(proximityLabel);
                if(!precise())nextCard.addView(button("Permitir localização",this::permissions));
                nextCard.addView(text(next.optString("name"),22,INK));
                String address=next.optString("address");
                if(!address.isEmpty())nextCard.addView(text(address,15,MUTED));
                Button attend=button("Atender",()->stopDetailsDialog(next));
                attend.setTextSize(20);
                nextCard.addView(attend,new LinearLayout.LayoutParams(-1,dp(56)));
                nextCard.addView(button("Navegar",()->chooseNavigation(next)));
            }
            l.addView(button("Ver todas as paradas",()->show(2)));
            l.addView(button("Finalizar rota",this::finishDriverTrip));
            row(l,button("Carga do dia",()->show(6)),button("Retornos",()->show(7)));
        }else{
            List<JSONObject> routes=db.routes();
            LinearLayout routeCard=card(l);
            if(routes.isEmpty()){
                Button start=button("Começar uma saída",this::newTrip);start.setTextSize(20);routeCard.addView(start);
                routeCard.addView(text("Nenhuma rota salva ainda.",13,MUTED));
            }else{
                Button start=button("Iniciar rota ▾",this::routePicker);start.setTextSize(20);
                routeCard.addView(start,new LinearLayout.LayoutParams(-1,dp(64)));
                routeCard.addView(text(routes.size()+" "+(routes.size()==1?"rota salva":"rotas salvas")+" • toque para escolher",13,MUTED));
            }
            row(l,button("Nova saída em branco",this::newTrip),button("Colar nomes",this::addClientsByName));
            l.addView(button("Mapa",()->show(0)));
        }

    }
    private int[] progress(long id){
        List<JSONObject> s=db.stops(id);int done=0;
        for(JSONObject x:s){String st=x.optString("status").isEmpty()?"pending":x.optString("status");if(!st.equals("pending")||x.optLong("delivered")>0)done++;}
        return new int[]{done,s.size()};
    }
    private void helpScreen(){
        LinearLayout l=list();
        l.addView(text("Como usar",24,INK));
        String[] steps={
            "1. Iniciar\nToque em Iniciar rota e escolha Confeitaria, Massas • Mauá ou Massas • Ribeirão.",
            "2. Atender\nAo chegar, o app pode avisar “Você chegou na …?” depois de alguns segundos parado. Toque em Atender, confira as quantidades e confirme.",
            "3. Terminar\nNa tela Hoje, toque em Finalizar rota e confira o dinheiro e os retornos."};
        for(String step:steps){
            LinearLayout box=card(l);
            box.addView(text(step,18,INK));
        }
        l.addView(button("Voltar",()->show(8)));
    }
    private void productsScreen(){
        LinearLayout l=list();
        l.addView(text("Produtos das notas",18,INK));
        l.addView(text("Todo produto lido em uma nota entra aqui automaticamente. Serve para conferir se o que veio na nota é o que você entrega.",13,MUTED));
        List<JSONObject> products=db.productCatalog();
        if(products.isEmpty())l.addView(text("Nenhum produto ainda. Leia uma nota ou digite os itens na conferência.",15,MUTED));
        for(JSONObject product:products)l.addView(text("• "+product.optString("name"),15,INK));
        l.addView(button("Voltar",()->show(8)));
    }
    private void syncOperation(){
        SharedPreferences settings=getSharedPreferences("operation",MODE_PRIVATE);
        long now=SystemClock.elapsedRealtime();
        if(sendingOperation||now<nextOperationSync||settings.getString("token","").isEmpty())return;
        long liveTrip=db.openTrip();
        nextOperationSync=now+(liveTrip!=0?5000:30000);
        sendingOperation=true;
        Location live=hasProximityFix()?new Location(proximityFix):null;
        String configuration=settings.getString("token","");
        worker.execute(()->{
            String status;
            boolean retry;
            try{
                OperationSync.send(db,settings,liveTrip,live);
                status="Verificado em "+date(System.currentTimeMillis());
                retry=false;
            }catch(Exception e){status="Envio pendente • "+e.getLocalizedMessage();retry=true;}
            if(configuration.equals(settings.getString("token","")))settings.edit().putString("status",status).apply();
            boolean backoff=retry;
            handler.post(()->{
                sendingOperation=false;
                if(backoff)nextOperationSync=SystemClock.elapsedRealtime()+30000;
            });
        });
    }
    private void operationSettings(){
        SharedPreferences settings=getSharedPreferences("operation",MODE_PRIVATE);
        LinearLayout form=column();
        form.setPadding(dp(20),dp(8),dp(20),dp(8));
        form.addView(text("Compartilha as entregas e a localização durante a rota com o gestor.",15,INK));
        EditText origin=new EditText(this),token=new EditText(this);
        origin.setSingleLine(true);origin.setHint("Endereço do servidor");
        origin.setText(settings.getString("origin",""));form.addView(origin);
        form.addView(text("Código deste aparelho",14,INK));
        token.setSingleLine(true);token.setHint("6 dígitos — veja em Parear aparelho");
        token.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        token.setText(settings.getString("token",""));form.addView(token);
        form.addView(text(settings.getString("status","Aguardando configuração"),14,MUTED));
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Painel do gestor").setView(form)
            .setPositiveButton("Conectar",null).setNegativeButton("Voltar",null)
            .setNeutralButton("Desconectar",(d,w)->settings.edit().clear().apply()).create();
        dialog.show();
        dialog.getButton(-1).setOnClickListener(v->{
            String address=origin.getText().toString().trim(),key=token.getText().toString().trim();
            try{OperationSync.endpoint(address);}catch(Exception e){origin.setError("Confira o endereço HTTPS ou localhost.");return;}
            if(key.isEmpty()){token.setError("Informe o código de 6 dígitos.");return;}
            if(!address.equals(settings.getString("origin",""))||!key.equals(settings.getString("token","")))
                settings.edit().clear().putString("origin",address).putString("token",key).putLong("since",System.currentTimeMillis()).apply();
            nextOperationSync=0;syncOperation();dialog.dismiss();toast("Conexão configurada.");
        });
    }
    private void moreScreen(){
        LinearLayout l=list();
        l.addView(text("Mais",18,INK));
        l.addView(button("Painel do gestor",this::operationSettings));
        l.addView(button("Mapa e GPS",()->show(0)));
        l.addView(button("Clientes",()->{clientDetail=0;show(1);}));
        l.addView(button("Histórico e resumo do dia",()->show(3)));
        l.addView(button("Rotas habituais",()->show(9)));
        l.addView(button("Como usar",()->show(11)));
        l.addView(button("Tamanho da letra",this::fontSizeDialog));
        l.addView(button("Relatório do dia em PDF",this::shareDayPdf));
        l.addView(button("Anotações",()->show(4)));
        row(l,button("Exportar backup",this::exportBackup),button("Restaurar",this::importBackup));
        l.addView(button("Preencher endereços pelo GPS",this::geocodeAllClients));
        l.addView(button("Produtos das notas",()->show(10)));
        l.addView(button("Foto da nota (IA Gemini) • chave",this::geminiKeyDialog));
        l.addView(button("Modelo do Gemini",this::geminiModelDialog));
        l.addView(button("Privacidade da leitura por IA",this::aiToggle));
        l.addView(button("Configurações",()->show(5)));
        l.addView(button("Sair do aplicativo",this::exitApp));
        l.addView(text("A gravação do GPS só acontece com o aplicativo aberto.",12,MUTED));
    }
    private void exitApp(){
        if(TrackingService.running){
            new AlertDialog.Builder(this).setTitle("Sair do aplicativo").setMessage("A gravação do percurso está ativa. Ao sair, o rastro para de ser registrado até você abrir o aplicativo de novo.")
                .setPositiveButton("Sair e parar",(d,w)->{stopService(new Intent(this,TrackingService.class));finish();}).setNegativeButton("Continuar gravando",null).show();
        }else finish();
    }
    private void settingsScreen(){
        LinearLayout l=list();
        l.addView(text("Configurações",18,INK));
        l.addView(button("Tamanho da letra",this::fontSizeDialog));
        l.addView(button("Permissões e localização",this::permissions));
        l.addView(button("Ajustar bateria do aplicativo",()->startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName())))));
        l.addView(button("Localização do aparelho",()->startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))));
        l.addView(button("Exportar backup",this::exportBackup));
        l.addView(button("Restaurar backup",this::importBackup));
        l.addView(button("Buscar endereços dos clientes",this::geocodeAllClients));
        l.addView(text("A gravação só acontece com o aplicativo aberto. Com o app em segundo plano o Android interrompe o serviço para economizar bateria; o percurso fica marcado como interrompido e pode ser retomado ao abrir o aplicativo.",13,MUTED));
    }
    private void exportBackup(){startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json").putExtra(Intent.EXTRA_TITLE,"saintdeni-rotas-backup.json"),10);}
    private void importBackup(){
        if(TrackingService.running){toast("Pause a gravação antes de restaurar.");return;}
        new AlertDialog.Builder(this).setTitle("Restaurar backup").setMessage("O arquivo escolhido substituirá todos os dados atuais. Exporte um backup antes de continuar.").setPositiveButton("Escolher arquivo",(d,w)->startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json"),11)).setNegativeButton("Cancelar",null).show();
    }
    private void notesScreen(){
        LinearLayout l=list();
        List<JSONObject> notes=db.visitNotesAll();
        if(notes.isEmpty()){l.addView(text("Ainda não há anotações. Ao chegar a um cliente, o aplicativo sugere registrar o que você observou.",17,MUTED));return;}
        for(JSONObject n:notes){LinearLayout box=card(l);
            box.addView(text(n.optString("client_name"),18,INK));
            box.addView(text(date(n.optLong("stopped_at"))+" • "+n.optString("trip_name"),12,MUTED));
            box.addView(text(n.optString("note"),15,INK));
            box.setOnClickListener(v->{clientDetail=n.optLong("client");show(1);});
        }
    }
    private void noteDialog(JSONObject client,double meters){noteDialog(client,meters,true);}
    private void noteDialog(JSONObject client,double meters,boolean markDelivered){
        if(trip==0||db.trip(trip)==null){boolean created=ensureTrip();if(created)editTripName();}
        long clientId=client.optLong("client")>0?client.optLong("client"):client.optLong("id");
        LinearLayout box=column();box.setPadding(dp(20),dp(8),dp(20),dp(8));
        box.addView(text(client.optString("name"),20,INK));
        String address=client.optString("address");if(address.isEmpty())address=client.optString("note");if(!address.isEmpty())box.addView(text(address,14,MUTED));
        box.addView(text(String.format(new Locale("pt","BR"),"Aproximadamente %d metros daqui.",Math.round(meters)),13,MUTED));
        EditText note=new EditText(this);note.setHint("O que deseja anotar?");
        note.setMinLines(4);note.setMaxLines(8);note.setGravity(Gravity.TOP);
        note.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE|android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        box.addView(note);ScrollView scroll=new ScrollView(this);scroll.addView(box);
        new AlertDialog.Builder(this).setTitle("Anotação da visita").setView(scroll)
            .setPositiveButton("Salvar",(d,w)->{
                if(note.getText().toString().trim().isEmpty()){toast("Escreva a anotação ou cancele.");return;}
                try{
                    db.addStop(trip,clientId);
                    long stopId=db.visitNote(trip,clientId,note.getText().toString());
                    if(markDelivered){
                        db.exec("UPDATE stops SET delivered=?,status='done' WHERE id=? AND delivered=0",System.currentTimeMillis(),stopId);
                        clearRoute();
                        askPaymentAfterNote(client,stopId);
                    }else{
                        clearRoute();
                        toast("Anotação salva. A entrega não foi marcada.");
                    }
                }catch(Exception e){error(e);}
            }).setNegativeButton("Cancelar",null).setNeutralButton("Nada a anotar",(d,w)->toast("Sem anotação. Nada foi alterado.")).show();
    }
    /** Após salvar a observação, pergunta a forma de pagamento para o relatório ficar completo. */
    private void askPaymentAfterNote(JSONObject client,long stopId){askPaymentAfterNote(client,stopId,0);}
    private void askPaymentAfterNote(JSONObject client,long stopId,int returnTab){
        String[] methods={"Não informado","Dinheiro","PIX","Boleto"};
        LinearLayout box=column();box.setPadding(dp(20),dp(8),dp(20),dp(8));
        box.addView(text("Entrega de "+client.optString("name")+" marcada como concluída às "+time(System.currentTimeMillis())+".",14,GREEN));
        box.addView(text("Como o cliente pagou?",16,INK));
        Spinner method=new Spinner(this);
        ArrayAdapter<String> adapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,methods);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);method.setAdapter(adapter);
        box.addView(method,new LinearLayout.LayoutParams(-1,dp(52)));
        CheckBox paid=new CheckBox(this);paid.setText("Já recebi o pagamento");box.addView(paid);
        new AlertDialog.Builder(this).setTitle("Pagamento").setView(box)
            .setPositiveButton("Salvar",(d2,w2)->{
                try{
                    int index=method.getSelectedItemPosition();String choice=index==0?"":methods[index];
                    if(paid.isChecked()&&choice.isEmpty()){toast("Escolha Dinheiro, PIX ou Boleto.");return;}
                    List<JSONObject> found=db.rows("SELECT * FROM stops WHERE id=?",""+stopId);
                    if(!found.isEmpty()){
                        db.saveStopDetails(stopId,found.get(0).optString("delivery_note"),choice,paid.isChecked());
                    }
                    show(returnTab);toast("Entrega e pagamento registrados em "+client.optString("name")+".");
                }catch(Exception e){error(e);}
            })
            .setNegativeButton("Pular",(d2,w2)->{show(returnTab);toast("Entrega concluída em "+client.optString("name")+". Pagamento não informado.");})
            .show();
    }
    private void arrived(){
        Location l=current();if(l==null)return;
        List<JSONObject> near=nearest(l,100);
        if(near.isEmpty()){List<JSONObject> any=nearest(l,Double.MAX_VALUE);
            new AlertDialog.Builder(this).setTitle("Nenhum cliente por perto").setMessage("Não encontrei cliente cadastrado em até 100 metros. Você pode cadastrar este ponto agora.")
                .setPositiveButton("Cadastrar cliente aqui",(d,w)->clientDialog(null,new GeoPoint(l.getLatitude(),l.getLongitude())))
                .setNeutralButton(any.isEmpty()?"Cancelar":"Anotar em "+any.get(0).optString("name"),(d,w)->{if(!any.isEmpty())noteDialog(any.get(0),any.get(0).optDouble("distance"));}).show();return;}
        if(near.size()==1){noteDialog(near.get(0),near.get(0).optDouble("distance"));return;}
        String[] labels=new String[near.size()];
        for(int i=0;i<near.size();i++)labels[i]=near.get(i).optString("name")+" • "+Math.round(near.get(i).optDouble("distance"))+" m";
        new AlertDialog.Builder(this).setTitle("Clientes próximos").setItems(labels,(d,which)->noteDialog(near.get(which),near.get(which).optDouble("distance"))).setNegativeButton("Cancelar",null).show();
    }
    private List<JSONObject> nearest(Location from,double limit){
        List<JSONObject> out=new ArrayList<>();
        for(JSONObject c:db.rows("SELECT * FROM clients")){float[] r=new float[1];Location.distanceBetween(from.getLatitude(),from.getLongitude(),c.optDouble("lat"),c.optDouble("lon"),r);
            if(r[0]<=limit){try{c.put("distance",(double)r[0]);}catch(Exception ignored){}out.add(c);}}
        out.sort((a,b)->Double.compare(a.optDouble("distance"),b.optDouble("distance")));return out;
    }
    /** Aviso de chegada: 50 m, precisão boa, parado ~5 s e sem insistência. */
    private void maybePromptArrival(Location l){
        if(!resumed||arrivalPromptVisible||busy)return;
        if(trip==0||!editable())return;
        if(tab!=0&&tab!=-1&&tab!=2)return;
        if(l==null||!l.hasAccuracy()||!ArrivalRules.usableFix(l.getAccuracy())){resetArrivalCandidate();return;}
        long now=SystemClock.elapsedRealtime();
        if(now<arrivalSuppressedUntil)return;
        JSONObject nearest=null;double best=Double.MAX_VALUE;
        for(JSONObject stop:db.stops(trip)){
            if(stop.optLong("delivered")>0&&!"partial".equals(stop.optString("status")))continue;
            float[] r=new float[1];
            Location.distanceBetween(l.getLatitude(),l.getLongitude(),stop.optDouble("lat"),stop.optDouble("lon"),r);
            if(ArrivalRules.withinRadius(r[0])&&r[0]<best){best=r[0];nearest=stop;}
        }
        if(nearest==null){resetArrivalCandidate();return;}
        long client=nearest.optLong("client");
        double moved=0;
        if(arrivalSince>0){
            float[] r=new float[1];
            Location.distanceBetween(arrivalAnchorLat,arrivalAnchorLon,l.getLatitude(),l.getLongitude(),r);
            moved=r[0];
        }
        boolean hasSpeed=l.hasSpeed();
        if(!ArrivalRules.slowEnough(l.getSpeed(),hasSpeed,moved,now-arrivalSince)){resetArrivalCandidate();return;}
        if(arrivalSince==0||client!=arrivalClient||ArrivalRules.drifted(moved)){
            arrivalClient=client;arrivalSince=now;
            arrivalAnchorLat=l.getLatitude();arrivalAnchorLon=l.getLongitude();
            return;
        }
        if(!ArrivalRules.dwelled(now-arrivalSince))return;
        if(!ArrivalRules.cooledDown(now,arrivalPromptAt))return;
        showArrivalBanner(nearest,best);
    }
    private void resetArrivalCandidate(){arrivalClient=0;arrivalSince=0;}
    private void showArrivalBanner(JSONObject stop,double meters){
        if(arrivalPromptVisible||root==null)return;
        arrivalPromptVisible=true;arrivalPromptAt=SystemClock.elapsedRealtime();
        LinearLayout banner=column();
        banner.setPadding(dp(14),dp(10),dp(14),dp(8));
        GradientDrawable bg=new GradientDrawable();bg.setColor(Color.WHITE);bg.setCornerRadius(dp(14));bg.setStroke(dp(2),GREEN);
        banner.setBackground(bg);
        banner.addView(text("Você chegou na "+stop.optString("name")+"?",18,INK));
        banner.addView(text("A cerca de "+Math.round(meters)+" m. Toque em Atender para registrar.",12,MUTED));
        LinearLayout actions=new LinearLayout(this);actions.setOrientation(LinearLayout.HORIZONTAL);
        Button at=button("Atender",()->{dismissArrival();stopDetailsDialog(stop);});
        Button note=button("Só anotar",()->{dismissArrival();noteDialog(stop,meters,false);});
        Button no=button("Agora não",()->{
            dismissArrival();
            arrivalSuppressedUntil=SystemClock.elapsedRealtime()+ArrivalRules.COOLDOWN_MS;
            resetArrivalCandidate();
        });
        for(Button b:new Button[]{at,note,no}){b.setTextSize(12);actions.addView(b,new LinearLayout.LayoutParams(0,-2,1));}
        banner.addView(actions);
        arrivalView=banner;
        root.addView(banner,Math.max(0,root.getChildCount()-1));
        arrivalFeedback();
        handler.postDelayed(()->{if(arrivalView==banner)dismissArrival();},20000);
    }
    private void dismissArrival(){
        if(arrivalView!=null&&arrivalView.getParent() instanceof ViewGroup)((ViewGroup)arrivalView.getParent()).removeView(arrivalView);
        arrivalView=null;arrivalPromptVisible=false;
    }
    private void arrivalFeedback(){
        try{
            android.os.Vibrator v=(android.os.Vibrator)getSystemService(VIBRATOR_SERVICE);
            if(v!=null){
                if(android.os.Build.VERSION.SDK_INT>=26)v.vibrate(android.os.VibrationEffect.createOneShot(80,android.os.VibrationEffect.DEFAULT_AMPLITUDE));
                else v.vibrate(80);
            }
        }catch(Exception ignored){}
    }
    /** Cliente marcado como ponto de partida (fábrica). Fica nas preferências, sem migração de banco. */
    private long baseClient(){
        long id=getSharedPreferences("rota",MODE_PRIVATE).getLong("base_client",0);
        if(id>0)return id;
        for(JSONObject c:db.rows("SELECT * FROM clients")){
            String name=c.optString("name").toLowerCase(new Locale("pt","BR"));
            String addr=(c.optString("address")+" "+c.optString("note")).toLowerCase(new Locale("pt","BR"));
            if(name.contains("fábrica")||name.contains("fabrica")||addr.contains("josé moreira")||addr.contains("jose moreira"))return c.optLong("id");
        }
        return 0;
    }
    private void markBaseClient(long id){getSharedPreferences("rota",MODE_PRIVATE).edit().putLong("base_client",id).apply();}
    /** Na fábrica: oferece iniciar o roteiro do dia ou finalizar o que está aberto. */
    private boolean factoryPromptIfNear(Location l){
        if(!editable())return false;
        long base=baseClient();if(base<=0)return false;
        List<JSONObject> found=db.rows("SELECT * FROM clients WHERE id=?",""+base);
        if(found.isEmpty())return false;
        JSONObject b=found.get(0);
        float[] d=new float[1];
        Location.distanceBetween(l.getLatitude(),l.getLongitude(),b.optDouble("lat"),b.optDouble("lon"),d);
        if(d[0]>150)return false;
        String key="fabrica:"+trip;
        if(prompted.contains(key))return false;
        prompted.add(key);
        factoryPrompt(b,Math.round(d[0]));
        return true;
    }
    private void factoryPrompt(JSONObject base,long meters){
        String address=base.optString("address");if(address.isEmpty())address=base.optString("note");
        if(!editable()){
            new AlertDialog.Builder(this).setTitle("Chegou na fábrica")
                .setMessage("Você está na "+base.optString("name")+(address.isEmpty()?"":"\n"+address)
                    +"\n\nNenhum roteiro aberto. Quer iniciar um?")
                .setPositiveButton("Iniciar roteiro",(d,w)->routePicker())
                .setNegativeButton("Agora não",null).show();
            return;
        }
        JSONObject current=db.trip(trip);
        String name=current==null?"roteiro":current.optString("name");
        int[] progress=progress(trip);
        int pending=progress[1]-progress[0];
        String message="Você está na "+base.optString("name")+" ("+meters+" m)"
            +(address.isEmpty()?"":" • "+address)
            +"\n\nRoteiro “"+name+"”: "+progress[0]+" de "+progress[1]+" clientes atendidos"
            +(pending==0?".":" • "+pending+" pendente(s).")
            +"\n\nFinalizar este roteiro?";
        new AlertDialog.Builder(this).setTitle("Chegou na fábrica • "+name)
            .setMessage(message)
            .setPositiveButton("Revisar fechamento",(d,w)->finishDriverTrip())
            .setNegativeButton("Continuar o roteiro",null)
            .show();
    }
    private void clientsScreen(){
        LinearLayout l=list();
        if(clientDetail!=0){clientDetailScreen(l);return;}
        l.addView(button("+ Cadastrar na minha localização",()->{Location x=current();if(x!=null)clientDialog(null,new GeoPoint(x.getLatitude(),x.getLongitude()));}));
        l.addView(button("Colar lista de nomes",this::addClientsByName));
        List<JSONObject> clients=db.rows("SELECT * FROM clients ORDER BY name COLLATE NOCASE");
        if(clients.isEmpty())l.addView(text("Cadastre o cliente ao chegar, com o GPS ligado. Sem localização a ordem por proximidade não funciona.",15,MUTED));
        for(JSONObject c:clients){LinearLayout box=card(l);box.addView(text(c.optString("name"),18,INK));String addr=c.optString("address");if(addr.isEmpty())addr=c.optString("note");if(!addr.isEmpty())box.addView(text(addr,14,MUTED));
            box.setOnClickListener(v->{clientDetail=c.optLong("id");show(1);});
            row(box,button("Adicionar à saída",()->{boolean created=ensureTrip();db.addStop(trip,c.optLong("id"));clearRoute();toast(created?"Saída criada. Dê um nome.":c.optString("name")+" na saída.");if(created)editTripName();}),button("Ficha",()->{clientDetail=c.optLong("id");show(1);}));
        }
    }
    private void clientDetailScreen(LinearLayout l){
        List<JSONObject> found=db.rows("SELECT * FROM clients WHERE id=?",""+clientDetail);
        if(found.isEmpty()){clientDetail=0;l.addView(text("Cliente não encontrado.",18,INK));l.addView(button("Voltar para clientes",()->show(1)));return;}
        JSONObject c=found.get(0);
        l.addView(button("← Voltar para clientes",()->{clientDetail=0;show(1);}));
        l.addView(text(c.optString("name"),22,INK));
        l.addView(text("Endereço",13,MUTED));
        String address=c.optString("address");
        l.addView(text(address.isEmpty()?(c.optString("note").isEmpty()?"Ainda sem endereço. Toque em Buscar endereço ou escreva em Editar.":c.optString("note")):address,16,INK));
        l.addView(text(String.format(Locale.US,"Local salvo: %.6f, %.6f",c.optDouble("lat"),c.optDouble("lon")),12,MUTED));
        row(l,button("Buscar endereço pelo GPS",()->lookupAddress(c.optLong("id"),c.optDouble("lat"),c.optDouble("lon"))),button("Navegar",()->chooseNavigation(c)));
        row(l,button("Adicionar à saída",()->{boolean created=ensureTrip();db.addStop(trip,c.optLong("id"));clearRoute();show(1);toast(created?"Saída criada. Dê um nome.":c.optString("name")+" na saída.");if(created)editTripName();}),button("Calcular caminho até aqui",()->calculate(List.of(point(c)))));
        row(l,button("Editar",()->clientDialog(c,point(c))),button("Ficha no mapa",()->{trip=db.openTrip();clearRoute();show(0);}));
        row(l,button(baseClient()==c.optLong("id")?"✓ Ponto de partida":"Marcar como ponto de partida",()->{markBaseClient(baseClient()==c.optLong("id")?0:c.optLong("id"));show(1);toast(baseClient()==c.optLong("id")?"Este cliente inicia os roteiros.":"Ponto de partida removido.");}),button("Relatório do dia (PDF)",this::shareDayPdf));
        l.addView(text("Embalagens com este cliente",18,INK));
        l.addView(text(balanceSummary(clientDetail),15,INK));
        row(l,button("Conferir saldo",()->countDialog(clientDetail)),button("Saldo inicial",()->openingDialog(clientDetail)));
        List<JSONObject> moves=db.movements(clientDetail,12);
        if(moves.isEmpty())l.addView(text("Sem movimentações registradas. Saldo desconhecido não é tratado como zero: use Conferir saldo na visita.",13,MUTED));
        for(JSONObject m:moves){String kind=m.optString("kind");
            String label=switch(kind){case "opening"->"Saldo inicial";case "loaded"->"Carregado no veículo";case "left"->"Deixado no cliente";case "collected"->"Recolhido";case "counted"->"Conferência física";default->"Ajuste";};
            l.addView(text(label+": "+m.optInt("qty")+" "+Containers.shortLabel(m.optString("container"))+" • "+date(m.optLong("time"))+(m.optString("note").isEmpty()?"":" • "+m.optString("note")),13,kind.equals("left")?INK:MUTED));
        }
        l.addView(text("Entregas deste cliente",18,INK));
        List<JSONObject> history=db.clientHistory(clientDetail);
        if(history.isEmpty())l.addView(text("Ainda não há entregas registradas. Adicione o cliente a um itinerário para começar.",14,MUTED));
        for(JSONObject h:history){LinearLayout box=card(l);boolean done=h.optLong("delivered")>0;
            box.addView(text(h.optString("trip_name"),17,INK));
            box.addView(text(stateLabel(h.optString("state"))+" • "+date(h.optLong("started")),12,MUTED));
            if(done)box.addView(text(isToday(h.optLong("delivered"))?"✓ Entregue hoje às "+time(h.optLong("delivered")):"✓ Entregue • "+date(h.optLong("delivered")),14,GREEN));
            else box.addView(text("Pendente neste itinerário",14,MUTED));
            if(!h.optString("delivery_note").isEmpty())box.addView(text("Nesta entrega: "+h.optString("delivery_note"),14,INK));
            box.addView(text(paymentSummary(h),14,h.optLong("paid_at")>0?GREEN:MUTED));
            long visitTrip=h.optLong("trip_id"),visitClient=clientDetail;
            row(box,button("PDF desta visita",()->{
                JSONObject visit=db.stop(visitTrip,visitClient);
                if(visit!=null)shareDeliveryPdf(List.of(visit));
            }),button("Abrir itinerário",()->{trip=visitTrip;clientDetail=0;clearRoute();show(2);}));

        }
    }
    /** Busca o endereço da coordenada e guarda; sem internet, avisa e mantém o que já existe. */
    private void lookupAddress(long clientId,double lat,double lon){
        if(lat==0&&lon==0){toast("Este cliente não tem coordenada. Cadastre no local ou edite o endereço.");return;}
        ProgressDialog progress=new ProgressDialog(this);progress.setMessage("Buscando endereço...");progress.setCancelable(true);progress.show();
        worker.execute(()->{
            String address=Geocode.reverse(getApplicationContext(),lat,lon);
            handler.post(()->{
                if(progress.isShowing())progress.dismiss();
                if(isDestroyed())return;
                if(address.isEmpty()){toast("Não consegui o endereço agora. O cliente continua salvo e você pode escrever o endereço em Editar.");return;}
                try{db.setAddress(clientId,address);if(clientDetail==clientId)show(1);else show(tab);toast("Endereço salvo: "+address);}catch(Exception e){error(e);}
            });
        });
    }
    private void clientDialog(JSONObject existing,GeoPoint p){
        LinearLayout box=column();box.setPadding(dp(20),0,dp(20),0);EditText name=new EditText(this);name.setHint("Nome do cliente");name.setSingleLine();box.addView(name);
        EditText note=new EditText(this);note.setHint("Endereço / portão / observações");box.addView(note);
        if(existing!=null){name.setText(existing.optString("name"));note.setText(existing.optString("note"));}
        // ponytail: geocodificação reversa via Geocoder do Android; sem fallback para API externa
        if(existing==null||existing.optString("note").isEmpty()){
            worker.execute(()->{String addr=reverseGeocode(p.getLatitude(),p.getLongitude());if(addr!=null)handler.post(()->{if(!isDestroyed()&&note.getText().length()==0)note.setText(addr);});});
        }
        box.addView(text(String.format(Locale.US,"Local: %.6f, %.6f",p.getLatitude(),p.getLongitude()),12,MUTED));
        AlertDialog d=new AlertDialog.Builder(this).setTitle(existing==null?"Salvar cliente aqui":"Editar cliente").setView(box).setPositiveButton("Salvar",null).setNegativeButton("Cancelar",null).create();d.show();
        d.getButton(-1).setOnClickListener(v->{String n=name.getText().toString().trim();if(n.isEmpty()){name.setError("Informe o nome");return;}
            try{boolean created=false;if(existing==null){long id=db.insert("clients",Store.values("name",n,"note",note.getText().toString(),"lat",p.getLatitude(),"lon",p.getLongitude()));created=ensureTrip();db.addStop(trip,id);clearRoute();}
            else db.exec("UPDATE clients SET name=?,note=? WHERE id=?",n,note.getText().toString(),existing.optLong("id"));d.dismiss();show(tab);if(created)editTripName();}catch(Exception e){error(e);}});
    }
    private void planScreen(){
        updateProximityOrder();
        LinearLayout l=list();
        if(trip==0){l.addView(text("Cadastre clientes para montar sua primeira rota.",18,INK));l.addView(button("Ver clientes",()->show(1)));l.addView(button("+ Novo itinerário",this::newTrip));return;}
        JSONObject t=db.trip(trip);
        if(t==null){trip=0;l.addView(text("Este itinerário não existe mais. Escolha outro no histórico.",18,INK));l.addView(button("Ver histórico",()->show(3)));return;}
        l.addView(text(t.optString("name"),18,INK));
        int[] p=progress(trip);
        l.addView(text(p[0]+" de "+p[1]+" clientes atendidos",14,MUTED));
        if(editable())row(l,button("Próximo cliente",this::navigateNext),button("Reordenar daqui",this::reorderPendingFromHere),button("Outras ações",()->itineraryOptions(t)));
        else l.addView(button("+ Nova saída",this::newTrip));
        List<JSONObject> stops=db.stops(trip);
        row(l,button("Adicionar clientes",()->show(1)),button("Colar lista de nomes",this::addClientsByName));
        for(int i=0;i<stops.size();i++){JSONObject s=stops.get(i);LinearLayout box=card(l);boolean done=s.optLong("delivered")>0;
            box.addView(text((i+1)+". "+s.optString("name"),20,INK));
            String st=s.optString("status").isEmpty()?"pending":s.optString("status");
            if(done&&!st.equals("partial"))statusBand(box,"ENTREGUE • "+date(s.optLong("delivered")),GREEN);
            else if(st.equals("pending"))statusBand(box,"PENDENTE",0xff6b7a75);
            else statusBand(box,Containers.statusLabel(st).toUpperCase(new Locale("pt","BR")),0xffb26a00);
            if(s.optLong("invoice")>0)box.addView(text("Nota fiscal deixada",13,MUTED));
            if(!s.optString("note").isEmpty())box.addView(text("Cliente: "+s.optString("note"),13,MUTED));
            if(!s.optString("delivery_note").isEmpty())box.addView(text("Nesta entrega: "+s.optString("delivery_note"),14,INK));
            box.addView(text(paymentSummary(s),14,s.optLong("paid_at")>0?GREEN:MUTED));
            if(!s.optString("missing_items").isEmpty())box.addView(text("Itens faltantes: "+s.optString("missing_items"),14,INK));
            if(s.optInt("night_trays",-1)>=0)box.addView(text("Telas da noite recolhidas: "+(s.optInt("night_trays")==1?"Sim":"Não"),14,MUTED));
            Button at=button(st.equals("pending")?"Atender":"Corrigir",()->stopDetailsDialog(s));at.setTextSize(16);box.addView(at);
            row(box,button("Navegar",()->chooseNavigation(s)),button("Mais opções",()->moreStopOptions(s)));
        }
    }
    private JSONObject nextDriverStop(){
        for(JSONObject stop:db.stops(trip)){
            if(stop.optLong("delivered")==0&&"pending".equals(stop.optString("status","pending")))return stop;
        }
        return null;
    }
    private void itineraryOptions(JSONObject t){
        String[] options={"Renomear a saída","Carga do dia","Retornos","Resumo e PDF","Reordenar o que falta daqui","Calcular a rota azul","Enviar ao Google Maps","Salvar como rota habitual","Embalagens desta saída","Colar lista de clientes"};
        new AlertDialog.Builder(this).setTitle("Outras ações").setItems(options,(d,w)->{try{switch(w){
            case 0->renameTrip();
            case 1->show(6);
            case 2->show(7);
            case 3->new AlertDialog.Builder(this).setTitle(t.optString("name")).setMessage(tripSummary(trip)).setPositiveButton("Fechar",null).setNeutralButton("Compartilhar PDF",(x,y)->shareDeliveryPdf(db.stops(trip))).show();
            case 4->reorderPendingFromHere();
            case 5->{List<GeoPoint> pts=new ArrayList<>();for(JSONObject s:db.stops(trip))if(s.optLong("delivered")==0)pts.add(point(s));calculate(pts);}
            case 6->exportGoogleItinerary();
            case 8->containersDialog();
            case 9->addClientsByName();
            default->saveAsRoute(trip);
        }}catch(Exception e){error(e);}}).show();
    }    /** Ordena as paradas por distância em linha reta, sem trânsito. */
    private void orderDialog(){
        List<JSONObject> stops=db.stops(trip);
        if(stops.size()<3){toast("Adicione pelo menos 3 clientes para ordenar.");return;}
        new AlertDialog.Builder(this).setTitle("Ordenar por proximidade")
            .setMessage("Vou colocar os clientes na ordem do caminho mais curto, em linha reta, sem considerar trânsito nem sentido das ruas. A ordem atual é substituída.")
            .setPositiveButton("Ordenar",(d,w)->{try{orderStops();}catch(Exception e){error(e);}})
            .setNegativeButton("Cancelar",null).show();
    }
    private void orderStops(){
        List<JSONObject> stops=db.stops(trip);
        Location fix=current();
        double[] start=fix==null?null:new double[]{fix.getLatitude(),fix.getLongitude()};
        List<double[]> points=new ArrayList<>();
        for(JSONObject s:stops)points.add(new double[]{s.optDouble("lat"),s.optDouble("lon")});
        int[] order=RoutePlanner.order(start,points);
        for(int i=0;i<order.length;i++)db.exec("UPDATE stops SET position=? WHERE id=?",i+1,stops.get(order[i]).optLong("id"));
        double km=RoutePlanner.length(start,points,order);
        clearRoute();show(2);
        toast("Ordem pronta: "+stops.size()+" clientes • "+String.format(new Locale("pt","BR"),"%.1f km",km)+" • "+Containers.statusLabel("pending"));
    }
    /** Cadastro rápido: cola ou digita nomes, um por linha, e inclui todos na saída. */
    private void addClientsByName(){
        EditText names=new EditText(this);names.setHint("Um nome por linha");names.setMinLines(6);names.setMaxLines(12);names.setGravity(Gravity.TOP);
        names.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE|android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        LinearLayout box=column();box.setPadding(dp(20),dp(8),dp(20),dp(8));
        box.addView(text("Cole a lista de clientes desta saída. Cada nome vira uma parada; a ordem é calculada depois por proximidade.",13,MUTED));box.addView(names);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Adicionar clientes").setView(box)
            .setPositiveButton("Adicionar",null).setNegativeButton("Cancelar",null).create();dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            try{
                String raw=names.getText().toString();
                List<String> list=new ArrayList<>();
                for(String part:raw.split("\\r?\\n|,|;")){String n=part.trim();if(!n.isEmpty()&&!list.contains(n))list.add(n);}
                if(list.isEmpty()){toast("Digite pelo menos um nome.");return;}
                boolean created=ensureTrip();
                Location fix=current();
                for(String n:list){
                    JSONObject found=null;
                    for(JSONObject c:db.rows("SELECT * FROM clients WHERE name=? COLLATE NOCASE",n)){found=c;}
                    long id;
                    if(found!=null)id=found.optLong("id");
                    else id=db.insert("clients",Store.values("name",n,"note","","lat",fix==null?0.0:fix.getLatitude(),"lon",fix==null?0.0:fix.getLongitude()));
                    db.addStop(trip,id);
                }
                dialog.dismiss();clearRoute();show(2);
                toast(list.size()+" cliente(s) na saída. Use Ordenar por proximidade para ajustar a ordem.");
                if(created)editTripName();
            }catch(Exception e){error(e);}
        });
    }
    private void containersDialog(){
        List<String> chosen=new ArrayList<>(db.containers(trip));
        boolean[] checked={chosen.contains(Containers.CAIXA),chosen.contains(Containers.TELA25),chosen.contains(Containers.TELA30)};
        String[] labels={Containers.label(Containers.CAIXA),Containers.label(Containers.TELA25),Containers.label(Containers.TELA30)};
        new AlertDialog.Builder(this).setTitle("Embalagens desta saída")
            .setMessage("Rota de confeitaria costuma usar só caixas. Desmarque as telas se esta saída não trabalha com elas.")
            .setMultiChoiceItems(labels,checked,(d,w,is)->checked[w]=is)
            .setPositiveButton("Salvar",(d,w)->{
                List<String> next=new ArrayList<>();
                for(int i=0;i<3;i++)if(checked[i])next.add(Containers.ALL.get(i));
                if(next.isEmpty()){toast("Escolha pelo menos uma embalagem.");return;}
                db.setContainers(trip,next);clearRoute();show(2);toast("Esta saída agora controla: "+Containers.summary(map("caixa",next.contains(Containers.CAIXA)?1:0,"tela25",next.contains(Containers.TELA25)?1:0,"tela30",next.contains(Containers.TELA30)?1:0)));
            }).setNegativeButton("Cancelar",null).show();
    }
    /**
     * Reordena apenas o que falta, a partir de onde você está agora.
     * As paradas já atendidas ficam no começo da lista, na ordem em que foram feitas.
     */
    private void reorderPendingFromHere(){
        if(!editable()){toast("Nenhum roteiro aberto.");return;}
        if(!hasProximityFix()){
            toast("Aguardando localização precisa para ordenar as paradas.");
            if(!precise())permissions();
            return;
        }
        updateProximityOrder();
        show(2);
    }
    private String proximityCaption(){return hasProximityFix()?"Cliente mais próximo":"Ordem salva • aguardando localização precisa";}
    private boolean hasProximityFix(){
        return proximityFix!=null&&TrackRules.fresh(SystemClock.elapsedRealtime(),
            proximityFix.getElapsedRealtimeNanos()/1_000_000,proximityFix.getAccuracy());
    }
    private boolean updateProximityOrder(){
        if(!hasProximityFix()||trip==0||!editable())return false;
        return db.orderPendingByDistance(trip,proximityFix.getLatitude(),proximityFix.getLongitude());
    }
    private void acceptProximityFix(Location location){
        if(!location.hasAccuracy()||!TrackRules.validCoordinate(location.getLatitude(),location.getLongitude())
            ||!TrackRules.fresh(SystemClock.elapsedRealtime(),location.getElapsedRealtimeNanos()/1_000_000,location.getAccuracy()))return;
        if(proximityFix!=null&&location.getElapsedRealtimeNanos()<proximityFix.getElapsedRealtimeNanos())return;
        boolean first=!hasProximityFix();
        proximityFix=location;
        boolean changed=updateProximityOrder();
        if((changed||first)&&editable()&&(tab==-1||tab==2))show(tab);
    }
    private void reorderDialog(){
        List<JSONObject> stops=db.stops(trip);
        String[] labels=new String[stops.size()];
        for(int i=0;i<stops.size();i++)labels[i]=(i+1)+". "+stops.get(i).optString("name");
        new AlertDialog.Builder(this).setTitle("Mover um cliente de lugar").setItems(labels,(d,w)->{
            JSONObject chosen=stops.get(w);String[] actions={"Subir uma posição","Descer uma posição"};
            new AlertDialog.Builder(this).setItems(actions,(x,y)->{db.moveStop(chosen.optLong("id"),y==0?-1:1);clearRoute();show(2);}).show();
        }).setNegativeButton("Cancelar",null).show();
    }
    private void moreStopOptions(JSONObject s){
        String[] options={"Editar observação","Situação do cliente","Ficha do cliente","Enviar PDF deste cliente","Pagamento","Conferir nota fiscal","Nota fiscal deixada","Remover da saída"};
        new AlertDialog.Builder(this).setTitle(s.optString("name")).setItems(options,(d,w)->{
            switch(w){
                case 0->noteOnlyDialog(s);
                case 1->situationDialog(s);
                case 2->{clientDetail=s.optLong("client");show(1);}
                case 3->shareDeliveryPdf(List.of(s));
                case 4->paymentDialog(s);
                case 5->invoiceDialog(s);
                case 6->new AlertDialog.Builder(this).setTitle("Deixou a nota fiscal?")
                    .setItems(new String[]{"Sim","Não"},(x,y)->{
                        db.exec("UPDATE stops SET invoice=? WHERE id=?",y==0?1:0,s.optLong("id"));
                        show(2);
                    }).setNegativeButton("Cancelar",null).show();
                default->new AlertDialog.Builder(this).setMessage("Remover esta parada da saída?").setPositiveButton("Remover",(x,y)->{db.exec("DELETE FROM stops WHERE id=?",s.optLong("id"));clearRoute();show(2);}).setNegativeButton("Voltar",null).show();
            }}).show();
    }
    private void noteOnlyDialog(JSONObject s){
        EditText note=new EditText(this);note.setHint("Observação desta entrega");note.setMinLines(3);note.setMaxLines(6);note.setGravity(Gravity.TOP);
        note.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE|android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        note.setText(s.optString("delivery_note"));
        LinearLayout box=column();box.setPadding(dp(20),dp(8),dp(20),dp(8));box.addView(note);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Observação").setView(box)
            .setPositiveButton("Salvar",null).setNegativeButton("Cancelar",null).create();dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            try{
                long now=System.currentTimeMillis();
                db.saveStopDetails(s.optLong("id"),note.getText().toString(),s.optString("payment_method"),s.optLong("paid_at")>0);
                db.exec("UPDATE stops SET delivered=?,status='done',stopped_at=? WHERE id=? AND delivered=0",now,now,s.optLong("id"));
                dialog.dismiss();
                long clientId=s.optLong("client")>0?s.optLong("client"):s.optLong("id");
                JSONObject client=new org.json.JSONObject();try{client.put("name",s.optString("name"));client.put("id",clientId);}catch(Exception ignored){}
                askPaymentAfterNote(client,s.optLong("id"),2);
            }catch(Exception e){error(e);}
        });
    }
    private void paymentDialog(JSONObject s){
        LinearLayout box=column();box.setPadding(dp(20),dp(8),dp(20),dp(8));
        String[] methods={"Não informado","Dinheiro","PIX","Boleto"};Spinner method=new Spinner(this);
        ArrayAdapter<String> adapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,methods);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);method.setAdapter(adapter);
        for(int i=1;i<methods.length;i++)if(methods[i].equals(s.optString("payment_method")))method.setSelection(i);
        box.addView(method,new LinearLayout.LayoutParams(-1,dp(52)));
        CheckBox paid=new CheckBox(this);paid.setText("Já recebi o pagamento");paid.setChecked(s.optLong("paid_at")>0);box.addView(paid);
        box.addView(text("Anotar boleto não significa que foi pago.",13,MUTED));
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Pagamento").setView(box).setPositiveButton("Salvar",null).setNegativeButton("Cancelar",null).create();dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            int index=method.getSelectedItemPosition();String choice=index==0?"":methods[index];
            if(paid.isChecked()&&choice.isEmpty()){toast("Escolha Dinheiro, PIX ou Boleto.");return;}
            try{db.saveStopDetails(s.optLong("id"),s.optString("delivery_note"),choice,paid.isChecked());dialog.dismiss();show(2);toast("Pagamento salvo.");}catch(Exception e){error(e);}
        });
    }
    private List<JSONObject> pendingStops(){
        updateProximityOrder();
        List<JSONObject> pending=new ArrayList<>();for(JSONObject s:db.stops(trip))if(s.optLong("delivered")==0&&"pending".equals(s.optString("status","pending")))pending.add(s);return pending;
    }
    private void navigateNext(){
        if(!editable()){toast("Abra ou crie um itinerário de entregas primeiro.");return;}
        List<JSONObject> stops=pendingStops();if(stops.isEmpty()){toast("Todas as entregas desta rota estão concluídas.");return;}chooseNavigation(stops.get(0));
    }
    private void chooseNavigation(JSONObject client){
        new AlertDialog.Builder(this).setTitle("Navegar • "+client.optString("name"))
            .setItems(new String[]{"Google Maps","Waze"},(d,which)->{
                double lat=client.optDouble("lat"),lon=client.optDouble("lon");
                if(which==0)launchNavigation(NavigationLinks.google(Collections.singletonList(new double[]{lat,lon})),"com.google.android.apps.maps");
                else launchNavigation(NavigationLinks.waze(lat,lon),"com.waze");
            }).setNegativeButton("Cancelar",null).show();
    }
    private void launchNavigation(String url,String appPackage){
        if(tab==0&&!TrackingService.running)toast("Gravação pausada. Inicie o GPS no mapa se quiser salvar o rastro.");
        Intent intent=new Intent(Intent.ACTION_VIEW,Uri.parse(url));
        try{startActivity(new Intent(intent).setPackage(appPackage));}catch(ActivityNotFoundException missing){
            try{startActivity(intent);}catch(ActivityNotFoundException noBrowser){toast("Instale Google Maps, Waze ou um navegador para abrir a rota.");}
        }
    }
    private void exportGoogleItinerary(){
        List<JSONObject> stops=pendingStops();if(stops.isEmpty()){toast("Não há clientes pendentes para enviar.");return;}
        int size=NavigationLinks.MAX_GOOGLE_STOPS;String[] groups=new String[(stops.size()+size-1)/size];
        for(int i=0;i<groups.length;i++){int from=i*size,to=Math.min(from+size,stops.size());groups[i]="Paradas "+(from+1)+" a "+to+" • "+stops.get(from).optString("name")+" → "+stops.get(to-1).optString("name");}
        new AlertDialog.Builder(this).setTitle("Enviar trecho ao Google Maps").setItems(groups,(dialog,which)->{
            int from=which*size,to=Math.min(from+size,stops.size());List<double[]> coords=new ArrayList<>();
            for(int i=from;i<to;i++)coords.add(new double[]{stops.get(i).optDouble("lat"),stops.get(i).optDouble("lon")});
            launchNavigation(NavigationLinks.google(coords),"com.google.android.apps.maps");
        }).setNegativeButton("Cancelar",null).show();
        toast("Trechos de até 4 clientes, na ordem da lista. Ao concluir, volte ao app e marque as entregas.");
    }
    private String paymentSummary(JSONObject s){
        String method=s.optString("payment_method");
        return (s.optLong("paid_at")>0?"Pago":"Pagamento pendente")
            +(method.isEmpty()?" • forma não informada":" • "+method)
            +(s.optLong("cash_cents")>0?" • "+InvoiceParser.money(s.optLong("cash_cents")):"")
            +(s.optLong("paid_at")>0?" • "+date(s.optLong("paid_at")):"");
    }
    private EditText driverQuantity(int quantity,String label){
        EditText field=new EditText(this);
        field.setSingleLine(true);
        field.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        field.setSelectAllOnFocus(true);
        field.setText(String.valueOf(quantity));
        field.setContentDescription(label);
        return field;
    }
    private LinearLayout quantityStepper(EditText field){
        LinearLayout row=new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        Button minus=button("−",()->adjustQuantity(field,-1));
        Button plus=button("+",()->adjustQuantity(field,1));
        minus.setTextSize(24);plus.setTextSize(24);
        field.setTextSize(20);
        field.setGravity(android.view.Gravity.CENTER);
        row.addView(minus,new LinearLayout.LayoutParams(dp(58),dp(54)));
        row.addView(field,new LinearLayout.LayoutParams(0,dp(54),1));
        row.addView(plus,new LinearLayout.LayoutParams(dp(58),dp(54)));
        return row;
    }
    private void adjustQuantity(EditText field,int delta){
        int value=0;
        try{
            String text=field.getText().toString().trim();
            if(!text.isEmpty())value=Integer.parseInt(text);
        }catch(NumberFormatException ignored){}
        value=Math.max(0,value+delta);
        field.setText(String.valueOf(value));
        field.setSelection(field.length());
    }
    private void stopDetailsDialog(JSONObject s){
        long clientId=s.optLong("client")>0?s.optLong("client"):s.optLong("id");
        try{
            if(trip==0||db.trip(trip)==null){boolean created=ensureTrip();if(created)editTripName();}
            db.addStop(trip,clientId);
            JSONObject stop=db.stop(trip,clientId);
            if(stop==null){toast("Não foi possível abrir a parada.");return;}
            JSONObject tr=db.trip(trip);long routeId=tr==null?0:tr.optLong("route");
            int[] predicted=new int[3];
            if(routeId>0)for(JSONObject rc:db.routeClients(routeId))if(rc.optLong("client")==clientId)predicted=new int[]{rc.optInt("caixa"),rc.optInt("tela25"),rc.optInt("tela30")};
            int[] out=new int[3],back=new int[3],loaded=new int[3];
            boolean hasDeliveryMovement=false;
            for(JSONObject m:db.visitMovements(trip,clientId)){
                int i=Containers.ALL.indexOf(m.optString("container"));if(i<0)continue;
                switch(m.optString("kind")){
                    case "left"->{out[i]+=m.optInt("qty");hasDeliveryMovement=true;}
                    case "collected"->{back[i]+=m.optInt("qty");hasDeliveryMovement=true;}
                    case "loaded"->loaded[i]+=m.optInt("qty");
                }
            }
            boolean repeated=stop.optLong("delivered")>0;
            List<String> kinds=db.containers(trip);
            if(!repeated&&!hasDeliveryMovement){
                for(String kind:kinds){int i=Containers.ALL.indexOf(kind);out[i]=predicted[i];}
            }
            LinearLayout fields=column();fields.setPadding(dp(20),dp(8),dp(20),dp(8));
            fields.addView(text(stop.optString("name"),22,INK));
            String address=stop.optString("address");
            if(!address.isEmpty())fields.addView(text(address,14,MUTED));
            if(!stop.optString("note").isEmpty())fields.addView(text(stop.optString("note"),14,MUTED));
            EditText[] leftFields=new EditText[3];
            EditText[] backFields=new EditText[3];
            boolean hasTrays=kinds.contains(Containers.TELA25)||kinds.contains(Containers.TELA30);
            boolean hasNight=hasTrays||stop.optInt("night_trays",-1)>=0;

            LinearLayout leftPanel=column(),backPanel=column();
            Button leftTab=button("Deixei",()->{});
            Button backTab=button("Recolhi",()->{});
            LinearLayout tabs=new LinearLayout(this);tabs.setOrientation(LinearLayout.HORIZONTAL);
            tabs.addView(leftTab,new LinearLayout.LayoutParams(0,dp(52),1));
            tabs.addView(backTab,new LinearLayout.LayoutParams(0,dp(52),1));
            leftTab.setTextSize(17);backTab.setTextSize(17);
            Runnable showLeft=()->{
                leftPanel.setVisibility(View.VISIBLE);backPanel.setVisibility(View.GONE);
                leftTab.setTextColor(GREEN);leftTab.setTypeface(null,android.graphics.Typeface.BOLD);
                leftTab.setBackgroundColor(0xFFE6F1EA);
                backTab.setTextColor(MUTED);backTab.setTypeface(null,android.graphics.Typeface.NORMAL);
                backTab.setBackgroundColor(0xFFF4F4F4);
            };
            Runnable showBack=()->{
                leftPanel.setVisibility(View.GONE);backPanel.setVisibility(View.VISIBLE);
                backTab.setTextColor(GREEN);backTab.setTypeface(null,android.graphics.Typeface.BOLD);
                backTab.setBackgroundColor(0xFFE6F1EA);
                leftTab.setTextColor(MUTED);leftTab.setTypeface(null,android.graphics.Typeface.NORMAL);
                leftTab.setBackgroundColor(0xFFF4F4F4);
            };
            leftTab.setOnClickListener(v->showLeft.run());
            backTab.setOnClickListener(v->showBack.run());
            fields.addView(tabs);

            leftPanel.addView(text("O que você deixou no cliente",16,INK));
            leftPanel.addView(text("Use + e − ou digite a quantidade.",12,MUTED));
            for(String k:kinds){
                int i=Containers.ALL.indexOf(k);if(i<0)continue;
                String label=Containers.label(k);
                leftPanel.addView(text(label+" deixadas",14,MUTED));
                leftFields[i]=driverQuantity(out[i],label+" deixadas");
                leftPanel.addView(quantityStepper(leftFields[i]));
            }

            backPanel.addView(text("O que você recolheu",16,INK));
            if(kinds.contains(Containers.CAIXA)){
                backPanel.addView(text("Caixas recolhidas",14,MUTED));
                backFields[0]=driverQuantity(back[0],"Caixas recolhidas");
                backPanel.addView(quantityStepper(backFields[0]));
            }
            if(hasTrays){
                backPanel.addView(text("Telas recolhidas",16,INK));
                backPanel.addView(text("Não precisa contar as telas recolhidas.",13,MUTED));
            }
            RadioGroup night=new RadioGroup(this);
            int yes=View.generateViewId(),no=View.generateViewId();
            if(hasNight){
                backPanel.addView(text("Recolheu as telas da noite?",16,INK));
                night.setOrientation(RadioGroup.HORIZONTAL);
                RadioButton yesButton=new RadioButton(this),noButton=new RadioButton(this);
                yesButton.setId(yes);yesButton.setText("Sim");
                noButton.setId(no);noButton.setText("Não");
                night.addView(yesButton,new RadioGroup.LayoutParams(0,dp(48),1));
                night.addView(noButton,new RadioGroup.LayoutParams(0,dp(48),1));
                int saved=stop.optInt("night_trays",-1);
                if(saved>=0)night.check(saved==1?yes:no);
                backPanel.addView(night);
            }
            fields.addView(leftPanel);
            fields.addView(backPanel);
            showLeft.run();
            if(hasTrays){
                fields.addView(text("As telas recolhidas não entram na conta: o gestor só precisa saber quantas foram deixadas e se as telas da noite voltaram.",12,MUTED));
            }
            long savedCash=stop.optLong("cash_cents");
            String savedMethod=stop.optString("payment_method").trim();
            String initialMethod=savedCash>0?"Dinheiro":(savedMethod.isEmpty()?"Não informado":savedMethod);
            final String[] chosenMethod={initialMethod.equals("Não informado")?"":initialMethod};
            fields.addView(text("Forma de pagamento",16,INK));
            Button payment=button(initialMethod,()->{});
            payment.setTextSize(16);
            payment.setContentDescription("Escolher forma de pagamento");
            final LinearLayout[] cashBlock={column()};
            payment.setOnClickListener(v->new AlertDialog.Builder(this).setTitle("Forma de pagamento")
                .setItems(new String[]{"Dinheiro","PIX","Boleto","Não informado"},(d,w)->{
                    String selected=new String[]{"Dinheiro","PIX","Boleto","Não informado"}[w];
                    chosenMethod[0]=selected.equals("Não informado")?"":selected;
                    payment.setText(selected);
                    cashBlock[0].setVisibility(selected.equals("Dinheiro")?View.VISIBLE:View.GONE);
                }).setNegativeButton("Cancelar",null).show());
            fields.addView(payment);
            EditText cash=new EditText(this);
            cash.setSingleLine(true);
            cash.setHint("Valor recebido (R$)");
            cash.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
            if(savedCash>0)cash.setText(java.math.BigDecimal.valueOf(savedCash,2).toPlainString().replace('.',','));
            addDriverField(cashBlock[0],"Recebi em dinheiro",cash,savedCash>0);
            fields.addView(cashBlock[0]);
            cashBlock[0].setVisibility(initialMethod.equals("Dinheiro")?View.VISIBLE:View.GONE);
            EditText missing=new EditText(this);
            missing.setHint("Produto e quantidade");
            missing.setText(stop.optString("missing_items"));
            addDriverField(fields,"Faltou item",missing,missing.length()>0);
            fields.setFocusableInTouchMode(true);
            fields.requestFocus();
            ScrollView scroll=new ScrollView(this);scroll.addView(fields);
            AlertDialog dialog=new AlertDialog.Builder(this).setTitle(repeated?"Corrigir entrega":"Atender parada").setView(scroll)
                .setPositiveButton("Salvar entrega",null).setNegativeButton("Cancelar",null).create();dialog.show();
            if(!repeated)fields.addView(button("Não consegui entregar",()->{dialog.dismiss();situationDialog(stop);}));
            final int[] expected=predicted;
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN|WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
                try{
                    String choice=chosenMethod[0];
                    long amount=0;
                    if("Dinheiro".equals(choice)){
                        String entered=cash.getText().toString().trim();
                        if(!entered.isEmpty()){
                            try{
                                if(!entered.matches("[0-9]+([,.][0-9]{1,2})?"))throw new NumberFormatException();
                                amount=new java.math.BigDecimal(entered.replace(',','.')).movePointRight(2).longValueExact();
                            }catch(ArithmeticException|NumberFormatException invalid){
                                cash.setError("Informe um valor como 25,50.");return;
                            }
                        }
                    }
                    boolean received="PIX".equals(choice)||"Cartão".equals(choice)||"Dinheiro".equals(choice)&&amount>0;
                    for(int i=0;i<leftFields.length;i++){
                        if(leftFields[i]!=null&&!readDriverQuantity(leftFields[i],out,i))return;
                    }
                    int[] backFinal=new int[3];
                    if(backFields[0]!=null&&!readDriverQuantity(backFields[0],backFinal,0))return;
                    String missingItems=missing.getText().toString().trim();
                    boolean partial=!missingItems.isEmpty();
                    for(String k:kinds){int i=Containers.ALL.indexOf(k);partial|=out[i]<expected[i];}
                    JSONObject previousState=db.visitState(trip,clientId);
                    int nightAnswer=night.getCheckedRadioButtonId();
                    db.saveDriverVisit(trip,clientId,out,backFinal,loaded,stop.optString("delivery_note"),stop.optLong("invoice")>0,
                        partial?"partial":"done",choice,received,missingItems,amount,nightAnswer==yes?1:nightAnswer==no?0:-1);
                    confirmFeedback();
                    dialog.dismiss();clearRoute();show(-1);
                    offerUndo(stop.optString("name"),clientId,previousState);
                }catch(Exception e){error(e);}
            });
        }catch(Exception e){error(e);}
    }
    private void addDriverField(LinearLayout parent,String label,View field,boolean expanded){
        Button toggle=button(label,()->{
            boolean opening=field.getVisibility()!=View.VISIBLE;
            field.setVisibility(opening?View.VISIBLE:View.GONE);
            if(opening&&field instanceof EditText edit){
                edit.requestFocus();
                ((android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE))
                    .showSoftInput(edit,android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
            }
        });
        parent.addView(toggle);
        field.setVisibility(expanded?View.VISIBLE:View.GONE);
        parent.addView(field);
    }
    private boolean readDriverQuantity(EditText field,int[] values,int index){
        String entered=field.getText().toString().trim();
        try{
            values[index]=entered.isEmpty()?0:Integer.parseInt(entered);
            if(values[index]>=0)return true;
        }catch(NumberFormatException ignored){}
        field.setError("Informe uma quantidade válida");
        field.requestFocus();
        return false;
    }
    private void offerUndo(String clientName,long clientId,JSONObject before){
        long savedTrip=trip;
        LinearLayout host=root;
        LinearLayout message=column();
        message.setBackgroundColor(Color.WHITE);
        message.addView(text("Entrega salva • "+clientName,15,INK));
        message.addView(button("Desfazer",()->{
            try{
                db.undoVisit(savedTrip,clientId,before);
                clearRoute();show(-1);
                toast("Entrega desfeita em "+clientName+".");
            }catch(Exception e){error(e);}
        }));
        host.addView(message,host.getChildCount()-1);
        handler.postDelayed(()->host.removeView(message),8000);
    }
    /** Relatório do dia: todas as saídas de hoje em um único PDF, com horário de chegada por cliente. */
    private void shareDayPdf(){shareDayPdf(null);}
    private void shareDayPdf(Runnable after){
        Calendar c=Calendar.getInstance();c.set(Calendar.HOUR_OF_DAY,0);c.set(Calendar.MINUTE,0);c.set(Calendar.SECOND,0);c.set(Calendar.MILLISECOND,0);
        long start=c.getTimeInMillis();
        List<JSONObject> sections=new ArrayList<>();
        try{
            for(JSONObject t:db.rows("SELECT * FROM trips WHERE started>=? ORDER BY started,id",""+start)){
                JSONObject section=new JSONObject().put("name",t.optString("name")).put("started",t.optLong("started"));
                List<JSONObject> sectionStops=db.stops(t.optLong("id"));
                sectionStops=reportVisits(sectionStops);
                section.put("stops",new org.json.JSONArray(sectionStops));
                sections.add(section);
            }
        }catch(Exception e){error(e);return;}
        if(sections.isEmpty()){toast("Nenhuma saída registrada hoje.");return;}
        String dayLabel=new SimpleDateFormat("dd/MM/yyyy",new Locale("pt","BR")).format(new Date(start));
        ProgressDialog progress=new ProgressDialog(this);progress.setMessage("Preparando relatório do dia...");progress.setCancelable(false);progress.show();
        worker.execute(()->{
            try{
                java.io.File file=DeliveryPdf.createDay(getApplicationContext(),dayLabel,sections);
                handler.post(()->{if(isDestroyed())return;progress.dismiss();sharePdfFile(file,"Relatório do dia • "+dayLabel);if(after!=null)after.run();});
            }catch(Exception e){handler.post(()->{if(!isDestroyed()){progress.dismiss();error(e);}});}
        });
    }
    private void sharePdfFile(java.io.File file,String subject){
        try{
            Uri uri=androidx.core.content.FileProvider.getUriForFile(this,getPackageName()+".files",file);
            Intent send=new Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM,uri)
                .putExtra(Intent.EXTRA_SUBJECT,subject).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            send.setClipData(ClipData.newRawUri(subject,uri));
            startActivity(Intent.createChooser(send,"Compartilhar PDF • WhatsApp, e-mail ou outro app"));
        }catch(Exception e){error(e);}
    }
    private void shareDeliveryPdf(List<JSONObject> stops){
        shareDeliveryPdf(stops, false, null);
    }
    private List<JSONObject> reportVisits(List<JSONObject> stops){
        List<JSONObject> visits=new ArrayList<>();
        for(JSONObject stop:stops){
            JSONObject visit=db.visitReport(stop.optLong("trip"),stop.optLong("client"));
            if(visit!=null)visits.add(visit);
        }
        return visits;
    }
    private void shareDeliveryPdf(List<JSONObject> selected, boolean directWhatsApp, Runnable onComplete){
        List<JSONObject> stops=reportVisits(selected);
        long tripId = stops.isEmpty() ? trip : stops.get(0).optLong("trip");
        JSONObject currentTrip=db.trip(tripId > 0 ? tripId : trip);
        String reportTitle=currentTrip==null?"Observações dos clientes":currentTrip.optString("name");
        if(!directWhatsApp && onComplete == null){
            new AlertDialog.Builder(this).setTitle("Relatório PDF • "+reportTitle)
                .setMessage("O relatório inclui "+stops.size()+" cliente(s) no formato consolidado com status, observações e pagamentos.")
                .setPositiveButton("WhatsApp",(d,w)->executeSharePdf(stops,reportTitle,true,null))
                .setNeutralButton("Outros apps",(d,w)->executeSharePdf(stops,reportTitle,false,null))
                .setNegativeButton("Cancelar",null).show();
            return;
        }
        executeSharePdf(stops,reportTitle,directWhatsApp,onComplete);
    }
    private void executeSharePdf(List<JSONObject> stops, String reportTitle, boolean directWhatsApp, Runnable onComplete){
        ProgressDialog progress=new ProgressDialog(this);progress.setMessage("Preparando relatório PDF...");progress.setCancelable(false);progress.show();
        worker.execute(()->{try{
            java.io.File file=DeliveryPdf.create(getApplicationContext(),reportTitle,stops);
            handler.post(()->{if(isDestroyed())return;progress.dismiss();
                try{
                    Uri uri=androidx.core.content.FileProvider.getUriForFile(this,getPackageName()+".files",file);
                    Intent send=new Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM,uri)
                        .putExtra(Intent.EXTRA_SUBJECT,"Relatório de entregas • "+reportTitle)
                        .putExtra(Intent.EXTRA_TEXT,"Relatório consolidado de entregas: "+reportTitle)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    send.setClipData(ClipData.newRawUri("Relatório de entregas",uri));
                    if(directWhatsApp){
                        send.setPackage("com.whatsapp");
                        try{
                            startActivity(send);
                        }catch(ActivityNotFoundException e1){
                            try{
                                send.setPackage("com.whatsapp.w4b");
                                startActivity(send);
                            }catch(ActivityNotFoundException e2){
                                send.setPackage(null);
                                startActivity(Intent.createChooser(send,"Compartilhar PDF • WhatsApp, e-mail ou outro app"));
                            }
                        }
                    }else{
                        startActivity(Intent.createChooser(send,"Compartilhar PDF • WhatsApp, e-mail ou outro app"));
                    }
                    if(onComplete!=null)onComplete.run();
                }catch(Exception e){error(e);}
            });
        }catch(Exception e){handler.post(()->{if(!isDestroyed()){progress.dismiss();error(e);}});}});
    }
    private void renameTrip(){editTripName();}
    private void editTripName(){
        JSONObject t=db.trip(trip);if(t==null){toast("Nenhum itinerário aberto.");return;}
        EditText n=new EditText(this);n.setText(t.optString("name"));n.setSingleLine();n.setSelectAllOnFocus(true);
        AlertDialog d=new AlertDialog.Builder(this).setTitle("Nome do itinerário")
            .setMessage("Dê um nome a esta rota. Ex.: Pães decorados; Pães frescos • Mauá; Pães frescos • Ribeirão Pires.")
            .setView(n)
            .setPositiveButton("Salvar",(x,w)->{String s=n.getText().toString().trim();if(!s.isEmpty())db.exec("UPDATE trips SET name=? WHERE id=?",s,trip);show(tab);})
            .setNegativeButton("Agora não",null).create();
        d.show();n.requestFocus();
        d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
    }
    private void calculate(List<GeoPoint> destinations){
        if(busy){toast("Aguarde o cálculo atual.");return;}if(destinations.isEmpty()){toast("Não há destinos pendentes.");return;}if(destinations.size()>24){toast("Calcule até 24 clientes por vez.");return;}
        Location l=current();if(l==null)return;
        Runnable go=()->{List<GeoPoint> pts=new ArrayList<>();pts.add(new GeoPoint(l.getLatitude(),l.getLongitude()));pts.addAll(destinations);busy=true;long generation=++routeGeneration;toast("Calculando caminho...");
            worker.execute(()->{try{Router.Route r=Router.calculate(pts);handler.post(()->{if(isDestroyed()||generation!=routeGeneration)return;busy=false;suggested=new ArrayList<>(r.points());routeSummary=String.format(new Locale("pt","BR"),"%.1f km • ~%d min • sem trânsito ao vivo",r.meters()/1000,Math.round(r.seconds()/60));show(0);});}
            catch(Exception e){handler.post(()->{if(isDestroyed()||generation!=routeGeneration)return;busy=false;error(e);});}});};
        if(getPreferences(0).getBoolean("routingConsent",false))go.run();else new AlertDialog.Builder(this).setTitle("Calcular caminho online").setMessage("Sua posição e os destinos selecionados serão enviados ao serviço público OSRM. Nomes e observações não são enviados. O serviço de demonstração pode ficar indisponível.").setPositiveButton("Calcular",(d,w)->{getPreferences(0).edit().putBoolean("routingConsent",true).apply();go.run();}).setNegativeButton("Cancelar",null).show();
    }
    private void renameDialog(String title,String current,long id,boolean route){
        EditText field=new EditText(this);
        field.setText(current);field.setSingleLine();field.setSelectAllOnFocus(true);
        new AlertDialog.Builder(this).setTitle(title).setView(field)
            .setPositiveButton("Salvar",(d,w)->{
                try{
                    String name=field.getText().toString().trim();
                    if(name.isEmpty()){toast("Informe um nome.");return;}
                    if(route)db.renameRoute(id,name);else db.renameTrip(id,name);
                    clearRoute();show(tab);toast("Nome atualizado para “"+name+"”.");
                }catch(Exception e){error(e);}
            }).setNegativeButton("Cancelar",null).show();
    }
    private void confirmDeleteTrip(JSONObject t){
        long id=t.optLong("id");
        new AlertDialog.Builder(this).setTitle("Excluir “"+t.optString("name")+"”?")
            .setMessage("Serão apagados o rastro, as paradas, as observações e as movimentações desta saída. Não tem como desfazer.")
            .setPositiveButton("Excluir",(d,w)->{
                try{
                    if(TrackingService.running&&trip==id)stopService(new Intent(this,TrackingService.class));
                    db.deleteTrip(id);
                    if(trip==id)trip=db.openTrip();
                    clearRoute();show(3);toast("Saída excluída.");
                }catch(Exception e){error(e);}
            }).setNegativeButton("Cancelar",null).show();
    }
    private void confirmDeleteRoute(JSONObject r){
        new AlertDialog.Builder(this).setTitle("Excluir “"+r.optString("name")+"”?")
            .setMessage("A rota habitual e a lista de clientes dela serão apagadas. As saídas já feitas continuam no histórico.")
            .setPositiveButton("Excluir",(d,w)->{
                try{db.deleteRoute(r.optLong("id"));show(9);toast("Rota habitual excluída.");}catch(Exception e){error(e);}
            }).setNegativeButton("Cancelar",null).show();
    }
    private void routesScreen(){
        LinearLayout l=list();
        l.addView(text("Rotas habituais",18,INK));
        l.addView(text("O modelo guarda nome, clientes e sequência. Editar ou apagar aqui não mexe nas saídas já registradas no histórico.",13,MUTED));
        List<JSONObject> routes=db.routes();
        if(routes.isEmpty())l.addView(text("Nenhuma rota habitual salva. Finalize uma saída e use Salvar como rota habitual.",15,MUTED));
        for(JSONObject r:routes){
            LinearLayout box=card(l);
            box.addView(text(r.optString("name"),17,INK));
            box.addView(text(r.optLong("clients")+" cliente(s)"+(r.optString("note").isEmpty()?"":" • "+r.optString("note")),13,MUTED));
            row(box,button("Iniciar",()->startFromRoute(r)),button("Renomear",()->renameDialog("Renomear rota habitual",r.optString("name"),r.optLong("id"),true)));
            box.addView(button("Excluir rota",()->confirmDeleteRoute(r)));
        }
        l.addView(button("Ver histórico",()->show(3)));
    }    private void invoiceDialog(JSONObject stop){
        long client=stop.optLong("client");
        JSONObject invoice=db.invoice(trip,client);
        if(invoice==null)pasteInvoice(stop);
        else conferenceDialog(stop,invoice);
    }
    private void pasteInvoice(JSONObject stop){
        long client=stop.optLong("client");
        EditText number=new EditText(this);
        number.setHint("Número da nota (opcional)");number.setSingleLine();
        EditText box=new EditText(this);
        if(!invoicePrefill.isEmpty()){box.setText(invoicePrefill);invoicePrefill="";}
        box.setHint("Produto;quantidade;preço");
        box.setMinLines(6);box.setMaxLines(12);box.setGravity(Gravity.TOP);
        LinearLayout container=column();container.setPadding(dp(20),dp(8),dp(20),dp(8));
        container.addView(text("Cole os itens da nota impressa, um por linha. Depois você ajusta o que foi entregue.",13,MUTED));
        container.addView(number);container.addView(box);
        ScrollView scroll=new ScrollView(this);scroll.addView(container);
        new AlertDialog.Builder(this).setTitle("Conferir nota • "+stop.optString("name")).setView(scroll)
            .setPositiveButton("Carregar itens",(d,w)->{
                try{
                    List<InvoiceParser.Item> items=InvoiceParser.parse(box.getText().toString());
                    if(items.isEmpty()){toast("Não consegui ler nenhum item. Use Produto;quantidade;preço.");return;}
                    long id=db.saveInvoice(trip,client,number.getText().toString(),items);
                    toast(items.size()+" item(ns) carregados.");
                    conferenceDialog(stop,db.rows("SELECT * FROM invoices WHERE id=?",""+id).get(0));
                }catch(Exception e){error(e);}
            }).setNegativeButton("Cancelar",null)
            .setNeutralButton("Foto da nota (IA)",(d,w)->captureInvoice(stop)).show();
    }
    private void captureInvoice(JSONObject stop){
        invoiceClient=stop.optLong("client");
        android.content.SharedPreferences prefs=getSharedPreferences("rota",MODE_PRIVATE);
        if(!prefs.getBoolean("ai_enabled",true)){toast("A leitura por IA está desligada em Configurações.");return;}
        String key=prefs.getString("gemini_key","");
        if(key.isBlank()){
            new AlertDialog.Builder(this).setTitle("Foto da nota com IA")
                .setMessage("Para ler a foto, informe a chave da API Gemini em Configurações → Foto da nota (IA). A chave fica só neste aparelho.")
                .setPositiveButton("Configurar",(d,w)->geminiKeyDialog()).setNegativeButton("Voltar",null).show();
            return;
        }
        if(!prefs.getBoolean("ai_consent",false)){askAiConsent();return;}
        try{
            java.io.File dir=new java.io.File(getCacheDir(),"captures");
            if(!dir.isDirectory()&&!dir.mkdirs())throw new java.io.IOException("Sem espaço para a foto");
            captureFile=new java.io.File(dir,"nota-"+System.currentTimeMillis()+".jpg");
            Uri uri=androidx.core.content.FileProvider.getUriForFile(this,getPackageName()+".files",captureFile);
            Intent take=new Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE)
                .putExtra(android.provider.MediaStore.EXTRA_OUTPUT,uri)
                .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            startActivityForResult(take,12);
        }catch(Exception e){error(e);}
    }
    private void readInvoicePhoto(java.io.File file){
        ProgressDialog progress=new ProgressDialog(this);progress.setMessage("Lendo a nota com IA...");progress.setCancelable(false);progress.show();
        worker.execute(()->{
            try{
                byte[] jpeg=jpegFromFile(file,1400);
                if(!file.delete())file.deleteOnExit();
                String key=getSharedPreferences("rota",MODE_PRIVATE).getString("gemini_key","");
                String model=getSharedPreferences("rota",MODE_PRIVATE).getString("gemini_model",InvoiceAi.DEFAULT_MODEL);
                List<InvoiceParser.Item> items=InvoiceAi.recognize(key,model,jpeg);
                handler.post(()->{
                    if(isDestroyed())return;
                    progress.dismiss();
                    if(items.isEmpty()){toast("A IA não encontrou itens nesta foto. Tente de novo ou digite os itens.");openInvoiceDialog();return;}
                    invoicePrefill=InvoiceAi.asText(items);
                    toast(items.size()+" item(ns) lidos da foto. Confira antes de carregar.");
                    openInvoiceDialog();
                });
            }catch(Exception e){
                handler.post(()->{
                    if(isDestroyed())return;
                    progress.dismiss();
                    readInvoiceFailed(e);
                });
            }
        });
    }
    private void readInvoiceFailed(Exception e){
        String message=e.getMessage()==null?"falha desconhecida":e.getMessage();
        new AlertDialog.Builder(this).setTitle("Não consegui ler a nota")
            .setMessage(message+"\n\nVocê pode tentar outra foto (de frente, sem sombra, com a tabela ocupando a tela) "
                +"ou digitar os itens no formato Produto;quantidade;preço.")
            .setPositiveButton("Tentar outra foto",(d,w)->openInvoiceDialog())
            .setNegativeButton("Digitar itens",(d,w)->openInvoiceDialog())
            .setNeutralButton("Ver chave da API",(d,w)->geminiKeyDialog())
            .show();
    }
    private void openInvoiceDialog(){
        JSONObject stop=db.stop(trip,invoiceClient);
        if(stop==null){toast("Parada não encontrada nesta saída.");return;}
        pasteInvoice(stop);
    }
    private static byte[] jpegFromFile(java.io.File file,int maxSide) throws Exception {
        android.graphics.BitmapFactory.Options bounds=new android.graphics.BitmapFactory.Options();
        bounds.inJustDecodeBounds=true;
        android.graphics.BitmapFactory.decodeFile(file.getAbsolutePath(),bounds);
        if(bounds.outWidth<=0||bounds.outHeight<=0)throw new java.io.IOException("Foto ilegível");
        int sample=1;
        int bigger=Math.max(bounds.outWidth,bounds.outHeight);
        while(bigger/sample>maxSide*2)sample*=2;
        android.graphics.BitmapFactory.Options options=new android.graphics.BitmapFactory.Options();
        options.inSampleSize=sample;
        android.graphics.Bitmap bitmap=android.graphics.BitmapFactory.decodeFile(file.getAbsolutePath(),options);
        if(bitmap==null)throw new java.io.IOException("Foto ilegível");
        int side=Math.max(bitmap.getWidth(),bitmap.getHeight());
        if(side>maxSide){
            float scale=(float)maxSide/side;
            android.graphics.Bitmap scaled=android.graphics.Bitmap.createScaledBitmap(bitmap,
                Math.max(1,Math.round(bitmap.getWidth()*scale)),Math.max(1,Math.round(bitmap.getHeight()*scale)),true);
            bitmap.recycle();bitmap=scaled;
        }
        java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();
        bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG,85,out);
        bitmap.recycle();
        return out.toByteArray();
    }
    private void askAiConsent(){
        new AlertDialog.Builder(this).setTitle("Enviar a foto da nota para leitura?")
            .setMessage("Para ler a nota, a foto desta conferência é enviada ao serviço Gemini, do Google. "
                +"A imagem pode conter nome, endereço e valores do seu cliente.\n\n"
                +"O envio é opcional: você pode digitar os itens manualmente em vez de usar a foto. "
                +"A foto original é apagada deste aparelho logo depois da leitura; a chave da API fica só aqui e não entra no backup.\n\n"
                +"Base legal: consentimento para este envio (LGPD, art. 7º, I). Você pode desligar a leitura por IA em Configurações.")
            .setPositiveButton("Autorizo o envio",(d,w)->{
                getSharedPreferences("rota",MODE_PRIVATE).edit().putBoolean("ai_consent",true).apply();
                toast("Consentimento registrado. Toque em Foto da nota (IA) de novo.");
            })
            .setNegativeButton("Não enviar",(d,w)->toast("Nada foi enviado. Você pode digitar os itens da nota."))
            .show();
    }
    private void aiToggle(){
        android.content.SharedPreferences prefs=getSharedPreferences("rota",MODE_PRIVATE);
        boolean enabled=prefs.getBoolean("ai_enabled",true);
        new AlertDialog.Builder(this).setTitle("Leitura de nota por IA")
            .setMessage(enabled?"A leitura por IA está ligada: a foto da nota é enviada ao Gemini quando você usa o botão. Desligar impede qualquer envio."
                :"A leitura por IA está desligada: nenhuma foto sai do aparelho. A conferência manual continua funcionando.")
            .setPositiveButton(enabled?"Desligar":"Ligar",(d,w)->{
                prefs.edit().putBoolean("ai_enabled",!enabled).apply();
                if(enabled)prefs.edit().putBoolean("ai_consent",false).apply();
                toast(enabled?"Leitura por IA desligada. Nada será enviado.":"Leitura por IA ligada.");
            })
            .setNeutralButton("Apagar consentimento",(d,w)->{
                prefs.edit().putBoolean("ai_consent",false).apply();
                toast("Consentimento apagado. O próximo envio pedirá autorização de novo.");
            })
            .setNegativeButton("Voltar",null).show();
    }
    private void geminiKeyDialog(){
        EditText key=new EditText(this);
        key.setText(getSharedPreferences("rota",MODE_PRIVATE).getString("gemini_key",""));
        key.setHint("AIza...");
        LinearLayout box=column();box.setPadding(dp(20),dp(8),dp(20),dp(8));
        box.addView(text("A chave fica só neste aparelho e não entra no backup.",13,MUTED));
        box.addView(key);
        ScrollView scroll=new ScrollView(this);scroll.addView(box);
        new AlertDialog.Builder(this).setTitle("Chave da API Gemini").setView(scroll)
            .setPositiveButton("Salvar",(d,w)->{
                getSharedPreferences("rota",MODE_PRIVATE).edit().putString("gemini_key",key.getText().toString().trim()).apply();
                toast("Chave salva.");
            }).setNegativeButton("Cancelar",null).show();
    }
    private void geminiModelDialog(){
        EditText model=new EditText(this);
        model.setText(getSharedPreferences("rota",MODE_PRIVATE).getString("gemini_model",InvoiceAi.DEFAULT_MODEL));
        model.setSingleLine();
        new AlertDialog.Builder(this).setTitle("Modelo do Gemini").setView(model)
            .setPositiveButton("Salvar",(d,w)->{
                String value=model.getText().toString().trim();
                getSharedPreferences("rota",MODE_PRIVATE).edit().putString("gemini_model",value.isEmpty()?InvoiceAi.DEFAULT_MODEL:value).apply();
                toast("Modelo salvo.");
            }).setNegativeButton("Cancelar",null).show();
    }
    private void conferenceDialog(JSONObject stop,JSONObject invoice){
        List<JSONObject> rows=db.invoiceItems(invoice.optLong("id"));
        if(rows.isEmpty()){pasteInvoice(stop);return;}
        int[] delivered=new int[rows.size()];
        List<InvoiceParser.Item> items=new ArrayList<>();
        for(int i=0;i<rows.size();i++){
            JSONObject r=rows.get(i);
            delivered[i]=r.optInt("delivered");
            items.add(new InvoiceParser.Item(r.optString("description"),r.optInt("qty"),r.optLong("unit_cents")));
        }
        LinearLayout container=column();container.setPadding(dp(20),dp(6),dp(20),dp(6));
        TextView total=text("",14,INK);
        Runnable refresh=()->{
            List<Integer> list=new ArrayList<>();
            for(int value:delivered)list.add(value);
            long invoiced=InvoiceParser.total(items);
            long due=InvoiceParser.payable(items,list);
            total.setText("Faturado "+InvoiceParser.money(invoiced)+"  •  Entregue "+InvoiceParser.money(due)+"  •  Diferença "+InvoiceParser.money(invoiced-due));
        };
        container.addView(text(stop.optString("name"),17,INK));
        container.addView(text("Ajuste a quantidade entregue de cada item. O total recalcula na hora.",13,MUTED));
        for(int i=0;i<rows.size();i++){
            JSONObject r=rows.get(i);
            container.addView(text(r.optString("description")+" — faturado "+r.optInt("qty")+" x "+InvoiceParser.money(r.optLong("unit_cents")),13,INK));
            EditText field=counterRow(container,"Entregue",delivered,i);
            field.addTextChangedListener(new android.text.TextWatcher(){
                public void beforeTextChanged(CharSequence s,int a,int b,int c){}
                public void onTextChanged(CharSequence s,int a,int b,int c){}
                public void afterTextChanged(android.text.Editable e){refresh.run();}
            });
        }
        container.addView(total);
        refresh.run();
        ScrollView scroll=new ScrollView(this);scroll.addView(container);
        new AlertDialog.Builder(this).setTitle("Conferência da nota").setView(scroll)
            .setPositiveButton("Assinar e gerar PDF",(d,w)->signatureDialog(stop,invoice,rows,delivered,items))
            .setNeutralButton("Trocar itens",(d,w)->pasteInvoice(stop))
            .setNegativeButton("Fechar",null).show();
    }
    private void signatureDialog(JSONObject stop,JSONObject invoice,List<JSONObject> rows,int[] delivered,List<InvoiceParser.Item> items){
        SignatureView signature=new SignatureView(this);
        LinearLayout container=column();container.setPadding(dp(20),dp(8),dp(20),dp(8));
        container.addView(text("Peça para o cliente assinar com o dedo. A data e a hora entram no comprovante.",13,MUTED));
        container.addView(signature,new LinearLayout.LayoutParams(-1,dp(200)));
        container.addView(button("Limpar assinatura",signature::clear));
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Assinatura do cliente").setView(container)
            .setPositiveButton("Salvar e gerar PDF",null)
            .setNegativeButton("Sem assinatura",(d,w)->{try{finishInvoice(stop,invoice,items,delivered,null);}catch(Exception e){error(e);}})
            .create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            try{
                java.io.File dir=new java.io.File(getCacheDir(),"reports");
                if(!dir.isDirectory()&&!dir.mkdirs())throw new java.io.IOException("Sem espaço para o comprovante");
                String path=signature.savePng(dir,"assinatura-"+invoice.optLong("id")+"-"+System.currentTimeMillis()+".png");
                if(path==null){toast("Assine antes de salvar, ou use Sem assinatura.");return;}
                dialog.dismiss();
                finishInvoice(stop,invoice,items,delivered,path);
            }catch(Exception e){error(e);}
        });
    }
    private void finishInvoice(JSONObject stop,JSONObject invoice,List<InvoiceParser.Item> items,int[] delivered,String signaturePath) throws Exception {
        long invoiceId=invoice.optLong("id");
        List<JSONObject> rows=db.invoiceItems(invoiceId);
        List<Integer> list=new ArrayList<>();
        for(int i=0;i<items.size();i++)list.add(i<delivered.length?Math.max(0,delivered[i]):items.get(i).qty());
        for(int i=0;i<rows.size();i++)db.setInvoiceItemDelivered(rows.get(i).optLong("id"),list.get(i));
        long signedAt=System.currentTimeMillis();
        db.setInvoiceSignature(invoiceId,signaturePath,signedAt);
        db.setInvoiceConference(invoiceId,signedAt);
        String clientName=stop.optString("name");
        String number=invoice.optString("number");
        ProgressDialog progress=new ProgressDialog(this);progress.setMessage("Gerando comprovante...");progress.setCancelable(false);progress.show();
        worker.execute(()->{
            try{
                java.io.File file=InvoicePdf.create(getApplicationContext(),clientName,number,items,list,signaturePath,signedAt,db.visitReport(invoice.optLong("trip"),invoice.optLong("client")));
                handler.post(()->{if(isDestroyed())return;progress.dismiss();sharePdfFile(file,"Conferência de nota • "+clientName);});
            }catch(Exception e){handler.post(()->{if(!isDestroyed()){progress.dismiss();error(e);}});}
        });
    }
    private void historyScreen(){
        LinearLayout l=list();
        row(l,button("Exportar backup",this::exportBackup),button("Restaurar",this::importBackup));
        row(l,button("+ Novo itinerário",this::newTrip),button("Iniciar rota habitual",this::routePicker));
        row(l,button("Relatório do dia (PDF)",this::shareDayPdf),button("Resumo do dia",this::daySummary));
        l.addView(button("Rotas habituais",()->show(9)));
        for(JSONObject t:db.rows("SELECT * FROM trips ORDER BY id DESC")){
            LinearLayout box=card(l);
            box.addView(text(t.optString("name"),18,INK));box.addView(text(stateLabel(t.optString("state"))+" • "+date(t.optLong("started")),13,MUTED));
            row(box,button("Ver mapa",()->{trip=t.optLong("id");clearRoute();show(0);}),button("Ver paradas",()->{trip=t.optLong("id");clearRoute();show(2);}));
            row(box,button("Resumo",()->new AlertDialog.Builder(this).setTitle(t.optString("name")).setMessage(tripSummary(t.optLong("id"))).setPositiveButton("Fechar",null).setNeutralButton("PDF / WhatsApp",(x,y)->shareDeliveryPdf(db.stops(t.optLong("id")))).show()),button("Salvar como rota habitual",()->saveAsRoute(t.optLong("id"))));
            row(box,button("Renomear",()->renameDialog("Renomear saída",t.optString("name"),t.optLong("id"),false)),button("Excluir",()->confirmDeleteTrip(t)));
            if(t.optString("state").equals("done"))box.addView(button("Reutilizar itinerário",()->{
                if(db.openTrip()!=0){toast("Finalize o percurso aberto antes de criar outro.");return;}
                trip=db.createTrip(t.optString("name"));for(JSONObject s:db.stops(t.optLong("id")))db.addStop(trip,s.optLong("client"));clearRoute();show(2);toast("Itinerário reutilizado como “"+t.optString("name")+"”.");
            }));
        }
        l.addView(button("Ajustar bateria do aplicativo",()->startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName())))));
        l.addView(text("A gravação acontece enquanto o aplicativo está aberto. Com a tela apagada ou o app em segundo plano, o Android interrompe o serviço e o percurso fica marcado como interrompido; abra o app e use Iniciar para continuar.\n\nSaintDeni Rotas 0.20 • desfazer entrega em 5 segundos • mapa online OpenStreetMap e rotas OSRM. Sem orientação por voz ou trânsito ao vivo. Os backups contêm suas localizações.",13,MUTED));
    }
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);
        if(request==12){if(result==RESULT_OK&&captureFile!=null&&captureFile.exists())readInvoicePhoto(captureFile);return;}
        if(result!=RESULT_OK||data==null||data.getData()==null)return;Uri uri=data.getData();
        if(request==11&&TrackingService.running){toast("Pause a gravação primeiro.");return;}
        if(request!=10&&request!=11)return;
        ProgressDialog progress=new ProgressDialog(this);progress.setMessage(request==10?"Exportando backup...":"Restaurando backup...");progress.setCancelable(false);progress.show();
        worker.execute(()->{try{
            if(request==10){byte[] bytes=db.backup().getBytes(StandardCharsets.UTF_8);try(java.io.OutputStream out=getContentResolver().openOutputStream(uri,"wt")){if(out==null)throw new java.io.IOException("Arquivo indisponível");out.write(bytes);}
                handler.post(()->{if(isDestroyed())return;progress.dismiss();toast("Backup exportado.");});return;}
            String json;
            try(java.io.InputStream in=getContentResolver().openInputStream(uri)){if(in==null)throw new java.io.IOException("Arquivo indisponível");json=new String(Router.readLimited(in,MAX_BACKUP_BYTES),StandardCharsets.UTF_8);}
            JSONObject parsed=db.validated(json);String summary=Store.summary(parsed);
            handler.post(()->{if(isDestroyed())return;progress.dismiss();
                new AlertDialog.Builder(this).setTitle("Substituir todos os dados?").setMessage("O arquivo contém "+summary+".\n\nOs dados atuais serão apagados e não há como desfazer. Se quiser guardar o que existe hoje, cancele e use Exportar backup.")
                    .setPositiveButton("Substituir",(d,w)->worker.execute(()->{try{db.replace(parsed);handler.post(()->{if(isDestroyed())return;trip=db.openTrip();clientDetail=0;clearRoute();show(3);toast("Backup restaurado.");});}catch(Exception e){handler.post(()->{if(!isDestroyed())error(e);});}}))
                    .setNegativeButton("Cancelar",null).show();});
        }catch(Exception e){handler.post(()->{if(!isDestroyed()){progress.dismiss();error(e);}});}});
    }
    /** Geocodificação reversa: Geocoder do aparelho com alternativa Nominatim (ver Geocode). */
    private String reverseGeocode(double lat,double lon){
        String found=Geocode.reverse(this,lat,lon);
        return found.isEmpty()?null:found;
    }
    /** Preenche o endereço dos clientes que têm coordenadas e ainda estão sem endereço salvo. */
    private void geocodeAllClients(){
        List<JSONObject> clients=db.rows("SELECT * FROM clients WHERE (address='' OR address IS NULL) AND lat!=0 AND lon!=0 ORDER BY name COLLATE NOCASE");
        if(clients.isEmpty()){toast("Todos os clientes com coordenada já têm endereço salvo.");return;}
        ProgressDialog progress=ProgressDialog.show(this,"Buscando endereços","0 de "+clients.size()+"…",true,false);
        worker.execute(()->{
            int done=0,filled=0;
            for(JSONObject c:clients){
                String addr=reverseGeocode(c.optDouble("lat"),c.optDouble("lon"));
                if(addr!=null){db.setAddress(c.optLong("id"),addr);filled++;}
                done++;int d=done,f=filled;
                handler.post(()->{if(!isDestroyed())progress.setMessage(d+" de "+clients.size()+" • "+f+" encontrados");});
                try{Thread.sleep(1100);}catch(InterruptedException ignored){}// ponytail: 1 req/s para não sobrecarregar o Nominatim; sem isso o serviço bloqueia
            }
            int ff=filled;
            handler.post(()->{if(isDestroyed())return;progress.dismiss();toast(ff+" endereço(s) salvo(s).");show(tab);});
        });
    }
}
