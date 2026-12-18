package br.com.mlluiz.rota;

import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import org.json.*;
import java.util.*;

public final class Store extends SQLiteOpenHelper {
    static final String[] TABLES={"clients","trips","points","stops"};
    static final String[] BACKUP={"clients","trips","points","stops","routes","route_clients","movements","invoices","invoice_items","products"};
    /** Embalagens padrão: caixas e os dois tipos de tela, que nunca se somam. */
    public static final String ALL_CONTAINERS="caixa,tela25,tela30";
    public Store(Context c){
        super(c,"routes.db",null,14);
        setWriteAheadLoggingEnabled(true);
    }
    @Override public void onConfigure(SQLiteDatabase db){db.setForeignKeyConstraintsEnabled(true);}
    @Override public void onCreate(SQLiteDatabase db){
        db.execSQL("CREATE TABLE clients(id INTEGER PRIMARY KEY, name TEXT NOT NULL, note TEXT NOT NULL, lat REAL NOT NULL, lon REAL NOT NULL, address TEXT NOT NULL DEFAULT '')");
        addColumn(db,"clients","archived INTEGER NOT NULL DEFAULT 0","archived");
        addDirectoryKey(db);
        addNightPickup(db);
        db.execSQL("CREATE TABLE trips(id INTEGER PRIMARY KEY, name TEXT NOT NULL, state TEXT NOT NULL, started INTEGER NOT NULL, ended INTEGER NOT NULL DEFAULT 0, route INTEGER NOT NULL DEFAULT 0, containers TEXT NOT NULL DEFAULT '"+ALL_CONTAINERS+"')");
        db.execSQL("CREATE TABLE points(id INTEGER PRIMARY KEY, trip INTEGER NOT NULL REFERENCES trips(id), lat REAL NOT NULL, lon REAL NOT NULL, time INTEGER NOT NULL, accuracy REAL NOT NULL, segment INTEGER NOT NULL)");
        db.execSQL("CREATE INDEX points_trip ON points(trip,id)");
        db.execSQL("CREATE TABLE stops(id INTEGER PRIMARY KEY, trip INTEGER NOT NULL REFERENCES trips(id), client INTEGER NOT NULL REFERENCES clients(id), position INTEGER NOT NULL, delivered INTEGER NOT NULL DEFAULT 0, delivery_note TEXT NOT NULL DEFAULT '', payment_method TEXT NOT NULL DEFAULT '', paid_at INTEGER NOT NULL DEFAULT 0, stopped_at INTEGER NOT NULL DEFAULT 0, invoice INTEGER NOT NULL DEFAULT 0, status TEXT NOT NULL DEFAULT 'pending', UNIQUE(trip,client))");
        addDriverFields(db);
        addVisitFieldsV14(db);
        addVisitTimes(db);
        db.execSQL("CREATE TABLE routes(id INTEGER PRIMARY KEY, name TEXT NOT NULL UNIQUE, note TEXT NOT NULL DEFAULT '', containers TEXT NOT NULL DEFAULT '"+ALL_CONTAINERS+"')");
        db.execSQL("CREATE TABLE route_clients(id INTEGER PRIMARY KEY, route INTEGER NOT NULL REFERENCES routes(id), client INTEGER NOT NULL REFERENCES clients(id), position INTEGER NOT NULL, caixa INTEGER NOT NULL DEFAULT 0, tela25 INTEGER NOT NULL DEFAULT 0, tela30 INTEGER NOT NULL DEFAULT 0, UNIQUE(route,client))");
        db.execSQL("CREATE TABLE movements(id INTEGER PRIMARY KEY, trip INTEGER NOT NULL DEFAULT 0, client INTEGER NOT NULL REFERENCES clients(id), container TEXT NOT NULL, kind TEXT NOT NULL, qty INTEGER NOT NULL, time INTEGER NOT NULL, note TEXT NOT NULL DEFAULT '')");
        db.execSQL("CREATE INDEX movements_client ON movements(client,container,kind)");
        db.execSQL("CREATE TABLE invoices(id INTEGER PRIMARY KEY, trip INTEGER NOT NULL REFERENCES trips(id), client INTEGER NOT NULL REFERENCES clients(id), number TEXT NOT NULL DEFAULT '', signature TEXT NOT NULL DEFAULT '', signed_at INTEGER NOT NULL DEFAULT 0, created_at INTEGER NOT NULL, conference_at INTEGER NOT NULL DEFAULT 0, UNIQUE(trip,client))");
        db.execSQL("CREATE TABLE invoice_items(id INTEGER PRIMARY KEY, invoice INTEGER NOT NULL REFERENCES invoices(id), position INTEGER NOT NULL, description TEXT NOT NULL, qty INTEGER NOT NULL, unit_cents INTEGER NOT NULL, delivered INTEGER NOT NULL)");
        db.execSQL("CREATE TABLE products(id INTEGER PRIMARY KEY, name TEXT NOT NULL UNIQUE COLLATE NOCASE)");
    }
    @Override public void onUpgrade(SQLiteDatabase db,int a,int b){
        if(a<2){
            db.execSQL("ALTER TABLE stops ADD COLUMN delivery_note TEXT NOT NULL DEFAULT ''");
            db.execSQL("ALTER TABLE stops ADD COLUMN payment_method TEXT NOT NULL DEFAULT ''");
            db.execSQL("ALTER TABLE stops ADD COLUMN paid_at INTEGER NOT NULL DEFAULT 0");
        }
        if(a<3){db.execSQL("ALTER TABLE stops ADD COLUMN stopped_at INTEGER NOT NULL DEFAULT 0");}
        if(a<4){
            db.execSQL("ALTER TABLE stops ADD COLUMN invoice INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE stops ADD COLUMN status TEXT NOT NULL DEFAULT 'pending'");
            db.execSQL("ALTER TABLE trips ADD COLUMN route INTEGER NOT NULL DEFAULT 0");
            db.execSQL("CREATE TABLE routes(id INTEGER PRIMARY KEY, name TEXT NOT NULL UNIQUE, note TEXT NOT NULL DEFAULT '', containers TEXT NOT NULL DEFAULT '"+ALL_CONTAINERS+"')");
            db.execSQL("CREATE TABLE route_clients(id INTEGER PRIMARY KEY, route INTEGER NOT NULL REFERENCES routes(id), client INTEGER NOT NULL REFERENCES clients(id), position INTEGER NOT NULL, caixa INTEGER NOT NULL DEFAULT 0, tela25 INTEGER NOT NULL DEFAULT 0, tela30 INTEGER NOT NULL DEFAULT 0, UNIQUE(route,client))");
            db.execSQL("CREATE TABLE movements(id INTEGER PRIMARY KEY, trip INTEGER NOT NULL DEFAULT 0, client INTEGER NOT NULL REFERENCES clients(id), container TEXT NOT NULL, kind TEXT NOT NULL, qty INTEGER NOT NULL, time INTEGER NOT NULL, note TEXT NOT NULL DEFAULT '')");
            db.execSQL("CREATE INDEX movements_client ON movements(client,container,kind)");
        }
        if(a<5){
            addColumn(db,"trips","containers TEXT NOT NULL DEFAULT '"+ALL_CONTAINERS+"'","containers");
            addColumn(db,"routes","containers TEXT NOT NULL DEFAULT '"+ALL_CONTAINERS+"'","containers");
        }
        if(a<6){addColumn(db,"clients","address TEXT NOT NULL DEFAULT ''","address");}
        if(a<7){
            db.execSQL("CREATE TABLE IF NOT EXISTS invoices(id INTEGER PRIMARY KEY, trip INTEGER NOT NULL REFERENCES trips(id), client INTEGER NOT NULL REFERENCES clients(id), number TEXT NOT NULL DEFAULT '', signature TEXT NOT NULL DEFAULT '', signed_at INTEGER NOT NULL DEFAULT 0, created_at INTEGER NOT NULL, conference_at INTEGER NOT NULL DEFAULT 0, UNIQUE(trip,client))");
            db.execSQL("CREATE TABLE IF NOT EXISTS invoice_items(id INTEGER PRIMARY KEY, invoice INTEGER NOT NULL REFERENCES invoices(id), position INTEGER NOT NULL, description TEXT NOT NULL, qty INTEGER NOT NULL, unit_cents INTEGER NOT NULL, delivered INTEGER NOT NULL)");
        }
        if(a<8){
            db.execSQL("CREATE TABLE IF NOT EXISTS products(id INTEGER PRIMARY KEY, name TEXT NOT NULL UNIQUE COLLATE NOCASE)");
            addColumn(db,"invoices","conference_at INTEGER NOT NULL DEFAULT 0","conference_at");
            try(Cursor items=db.rawQuery("SELECT DISTINCT description FROM invoice_items",null)){
                while(items.moveToNext()){
                    String name=items.getString(0)==null?"":items.getString(0).trim();
                    if(!name.isEmpty())db.execSQL("INSERT OR IGNORE INTO products(name) VALUES(?)",new Object[]{name});
                }
            }
        }
        if(a<9)addDriverFields(db);
        if(a<10)addVisitTimes(db);
        if(a<11)addColumn(db,"clients","archived INTEGER NOT NULL DEFAULT 0","archived");
        if(a<12)addDirectoryKey(db);
        if(a<13)addNightPickup(db);
        if(a<14)addVisitFieldsV14(db);
    }
    private static void addVisitFieldsV14(SQLiteDatabase db){
        addColumn(db,"stops","load_confirmed INTEGER NOT NULL DEFAULT 0","load_confirmed");
        addColumn(db,"stops","returned_items TEXT NOT NULL DEFAULT ''","returned_items");
    }
    private static void addNightPickup(SQLiteDatabase db){
        addColumn(db,"clients","night_pickup INTEGER NOT NULL DEFAULT 0","night_pickup");
    }
    private static void addDirectoryKey(SQLiteDatabase db){
        addColumn(db,"clients","directory_id TEXT NOT NULL DEFAULT ''","directory_id");
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS clients_directory_id ON clients(directory_id) WHERE directory_id!=''");
    }

    synchronized void applyDirectory(JSONArray directory) throws JSONException {
        SQLiteDatabase db=getWritableDatabase();
        db.beginTransaction();
        try{
            Map<String,Long> existing=new HashMap<>();
            for(JSONObject c:rows("SELECT id,directory_id FROM clients WHERE directory_id!='' AND archived=0"))
                existing.put(c.getString("directory_id"),c.getLong("id"));
            Set<String> received=new HashSet<>();
            for(int i=0;i<directory.length();i++){
                JSONObject client=directory.getJSONObject(i);
                String key=client.getString("id"),name=client.getString("name"),address=client.getString("address");
                double lat=client.getDouble("lat"),lon=client.getDouble("lon");
                if(!key.matches("[0-9a-f]{32}")||!received.add(key)||name.trim().isEmpty()||address.trim().isEmpty()||!TrackRules.validCoordinate(lat,lon))
                    throw new JSONException("Cadastro de cliente inválido");
                ContentValues fields=values("name",name,"address",address,"lat",lat,"lon",lon,"archived",0,"night_pickup",client.optBoolean("nightPickup")?1:0);
                if(db.update("clients",fields,"directory_id=?",new String[]{key})==0){
                    fields.put("directory_id",key);
                    fields.put("note","");
                    db.insertOrThrow("clients",null,fields);
                }
                existing.remove(key);
            }
            for(long removed:existing.values())archiveClient(removed);
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
    }
    private static void addVisitTimes(SQLiteDatabase db){
        addColumn(db,"stops","visit_start INTEGER NOT NULL DEFAULT 0","visit_start");
        addColumn(db,"stops","visit_end INTEGER NOT NULL DEFAULT 0","visit_end");
    }
    public JSONObject openVisit(long trip){
        List<JSONObject> rows=rows("SELECT s.*,c.name FROM stops s JOIN clients c ON c.id=s.client WHERE trip=? AND visit_start>0 AND visit_end=0 LIMIT 1",""+trip);
        return rows.isEmpty()?null:rows.get(0);
    }
    public synchronized void beginVisit(long trip,long client){
        exec("UPDATE stops SET visit_start=? WHERE trip=? AND client=? AND visit_start=0 AND delivered=0",System.currentTimeMillis(),trip,client);
    }
    public static String visitTime(JSONObject stop){
        long start=stop.optLong("visit_start"),end=stop.optLong("visit_end");
        if(start<=0)return "";
        var fmt=new java.text.SimpleDateFormat("HH:mm:ss",new Locale("pt","BR"));
        String arrival="Chegada "+fmt.format(new Date(start));
        if(end<=0)return arrival+" • em andamento";
        long seconds=Math.max(0,end-start)/1000;
        return arrival+" • Saída "+fmt.format(new Date(end))+" • Permanência "+seconds/60+" min "+seconds%60+" s";
    }
    private static void addDriverFields(SQLiteDatabase db){
        addColumn(db,"stops","missing_items TEXT NOT NULL DEFAULT ''","missing_items");
        addColumn(db,"stops","cash_cents INTEGER NOT NULL DEFAULT 0","cash_cents");
        addColumn(db,"stops","night_trays INTEGER NOT NULL DEFAULT -1","night_trays");
    }
    /** Acrescenta a coluna só quando ela ainda não existe (banco de versão intermediária). */
    private static void addColumn(SQLiteDatabase db,String table,String definition,String column){
        try(Cursor c=db.rawQuery("PRAGMA table_info("+table+")",null)){
            while(c.moveToNext())if(column.equals(c.getString(1)))return;
        }
        db.execSQL("ALTER TABLE "+table+" ADD COLUMN "+definition);
    }
    public synchronized List<JSONObject> rows(String sql,String... args){
        List<JSONObject> out=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery(sql,args)){
            while(c.moveToNext()){
                JSONObject o=new JSONObject();
                for(int i=0;i<c.getColumnCount();i++){
                    Object v=switch(c.getType(i)){case Cursor.FIELD_TYPE_INTEGER -> c.getLong(i); case Cursor.FIELD_TYPE_FLOAT -> c.getDouble(i); case Cursor.FIELD_TYPE_NULL -> JSONObject.NULL; case Cursor.FIELD_TYPE_BLOB -> throw new IllegalStateException("BLOB não suportado"); case Cursor.FIELD_TYPE_STRING -> c.getString(i); default -> throw new IllegalStateException("Tipo SQLite desconhecido");};
                    try{o.put(c.getColumnName(i),v);}catch(JSONException e){throw new IllegalStateException(e);}
                } out.add(o);
            }
        } return out;
    }
    public synchronized long insert(String table,ContentValues v){return getWritableDatabase().insertOrThrow(table,null,v);}
    public static ContentValues values(Object... kv){
        ContentValues v=new ContentValues();
        for(int i=0;i<kv.length;i+=2){Object x=kv[i+1];String k=(String)kv[i];
            if(x instanceof Double d)v.put(k,d);else if(x instanceof Float f)v.put(k,f);else if(x instanceof Number n)v.put(k,n.longValue());else v.put(k,x.toString());}
        return v;
    }
    public synchronized void exec(String sql,Object... args){getWritableDatabase().execSQL(sql,args);}
    public JSONObject trip(long id){List<JSONObject> a=rows("SELECT * FROM trips WHERE id=?",""+id);return a.isEmpty()?null:a.get(0);}
    public long openTrip(){List<JSONObject> a=rows("SELECT id FROM trips WHERE state!='done' ORDER BY id DESC LIMIT 1");return a.isEmpty()?0:a.get(0).optLong("id");}
    public long createTrip(String name){return insert("trips",values("name",name,"state","planned","started",System.currentTimeMillis()));}
    public void addStop(long trip,long client){exec("INSERT OR IGNORE INTO stops(trip,client,position) SELECT ?,?,COALESCE(MAX(position),0)+1 FROM stops WHERE trip=?",trip,client,trip);}
    public List<JSONObject> stops(long trip){return rows("SELECT s.*,c.night_pickup,c.name,c.note,c.address,c.lat,c.lon FROM stops s JOIN clients c ON c.id=s.client WHERE trip=? ORDER BY position,id",""+trip);}    public JSONObject stop(long trip,long client){List<JSONObject> a=rows("SELECT s.*,c.night_pickup FROM stops s JOIN clients c ON c.id=s.client WHERE s.trip=? AND s.client=?",""+trip,""+client);return a.isEmpty()?null:a.get(0);}
    public synchronized long visitNote(long trip,long client,String note){
        addStop(trip,client);
        List<JSONObject> found=rows("SELECT id FROM stops WHERE trip=? AND client=?",""+trip,""+client);
        if(found.isEmpty())throw new IllegalStateException("Não foi possível registrar a visita");
        long stopId=found.get(0).optLong("id");
        exec("UPDATE stops SET delivery_note=?,stopped_at=? WHERE id=?",note.trim(),System.currentTimeMillis(),stopId);
        return stopId;
    }
    public long[] mapStats(long trip){
        List<JSONObject> a=rows("SELECT (SELECT COUNT(*) FROM points WHERE trip=?)p,(SELECT COUNT(*) FROM stops WHERE trip=?)s,(SELECT COALESCE(SUM(delivered>0),0) FROM stops WHERE trip=?)d",""+trip,""+trip,""+trip);
        if(a.isEmpty())return new long[]{0,0,0};
        JSONObject o=a.get(0);return new long[]{o.optLong("p"),o.optLong("s"),o.optLong("d")};
    }
    public List<JSONObject> visitNotes(long trip){return rows("SELECT s.client,s.delivery_note AS note,s.stopped_at,t.id AS trip_id,t.name AS trip_name,t.started FROM stops s JOIN trips t ON t.id=s.trip WHERE s.trip=? AND s.delivery_note!='' ORDER BY s.stopped_at ASC",""+trip);}
    public List<JSONObject> visitNotesAll(){return rows("SELECT s.client,s.delivery_note AS note,s.stopped_at,s.delivered,t.id AS trip_id,t.name AS trip_name,t.started,t.state,c.name AS client_name,c.note AS client_note FROM stops s JOIN trips t ON t.id=s.trip JOIN clients c ON c.id=s.client WHERE s.delivery_note!='' ORDER BY s.stopped_at DESC");}
    public List<JSONObject> clientHistory(long client){
        return rows("SELECT t.id AS trip_id,t.name AS trip_name,t.state,t.started,s.delivered,s.delivery_note,s.payment_method,s.paid_at,s.stopped_at,s.invoice,s.status,s.visit_start,s.visit_end,s.cash_cents,s.missing_items,s.returned_items,s.night_trays FROM stops s JOIN trips t ON t.id=s.trip WHERE s.client=? ORDER BY t.id DESC",""+client);
    }
    static boolean isPaid(JSONObject stop){
        return !"PIX".equals(stop.optString("payment_method"))&&stop.optLong("paid_at")>0;
    }
    public synchronized void saveStopDetails(long id,String note,String method,boolean paid){
        if(!List.of("","Não pagou","Dinheiro","PIX","Boleto").contains(method))throw new IllegalArgumentException("Forma de pagamento inválida");
        if(paid&&(method.isEmpty()||method.equals("Não pagou")))throw new IllegalArgumentException("Escolha como o cliente pagou");
        List<JSONObject> matches=rows("SELECT paid_at FROM stops WHERE id=?",""+id);
        if(matches.isEmpty())throw new IllegalArgumentException("Entrega não encontrada");
        long previous=matches.get(0).optLong("paid_at");
        long paidAt=paid&&!"PIX".equals(method)?(previous>0?previous:System.currentTimeMillis()):0;
        exec("UPDATE stops SET delivery_note=?,payment_method=?,paid_at=?,cash_cents=CASE WHEN ? THEN cash_cents ELSE 0 END WHERE id=?",note.trim(),method,paidAt,paid&&method.equals("Dinheiro")?1:0,id);
    }
    public synchronized void moveStop(long id,int delta){
        SQLiteDatabase db=getWritableDatabase(); db.beginTransaction();
        try{
            JSONObject s=rows("SELECT * FROM stops WHERE id=?",""+id).get(0);
            List<JSONObject> all=stops(s.optLong("trip")); int at=-1;
            for(int i=0;i<all.size();i++)if(all.get(i).optLong("id")==id)at=i;
            int to=at+delta;
            if(at>=0&&to>=0&&to<all.size()){
                Collections.swap(all,at,to);
                for(int i=0;i<all.size();i++)exec("UPDATE stops SET position=? WHERE id=?",i+1,all.get(i).optLong("id"));
            } db.setTransactionSuccessful();
        }finally{db.endTransaction();}
    }

    // ---------- rotas habituais (modelo) ----------
    public synchronized long saveRoute(String name,String note){
        List<JSONObject> found=rows("SELECT id FROM routes WHERE name=?",name);
        if(!found.isEmpty()){exec("UPDATE routes SET note=? WHERE id=?",note,found.get(0).optLong("id"));return found.get(0).optLong("id");}
        return insert("routes",values("name",name,"note",note));
    }
    /** Tipos de embalagem que esta saída controla, na ordem fixa de Containers.ALL. */
    public List<String> containers(long tripId){
        List<JSONObject> a=rows("SELECT containers FROM trips WHERE id=?",""+tripId);
        return parseContainers(a.isEmpty()?ALL_CONTAINERS:a.get(0).optString("containers"));
    }
    public List<String> routeContainers(long route){
        List<JSONObject> a=rows("SELECT containers FROM routes WHERE id=?",""+route);
        return parseContainers(a.isEmpty()?ALL_CONTAINERS:a.get(0).optString("containers"));
    }
    public void setContainers(long tripId,List<String> chosen){exec("UPDATE trips SET containers=? WHERE id=?",joinContainers(chosen),tripId);}
    public void setRouteContainers(long route,List<String> chosen){exec("UPDATE routes SET containers=? WHERE id=?",joinContainers(chosen),route);}
    static List<String> parseContainers(String csv){
        List<String> out=new ArrayList<>();
        for(String k:Containers.ALL)if(csv!=null&&csv.contains(k))out.add(k);
        return out.isEmpty()?new ArrayList<>(Containers.ALL):out;
    }
    static String joinContainers(List<String> chosen){
        StringBuilder b=new StringBuilder();
        for(String k:Containers.ALL)if(chosen.contains(k)){if(b.length()>0)b.append(',');b.append(k);}
        return b.length()==0?ALL_CONTAINERS:b.toString();
    }
    public List<JSONObject> routes(){return rows("SELECT r.*,(SELECT COUNT(*) FROM route_clients rc WHERE rc.route=r.id)clients FROM routes r ORDER BY r.name COLLATE NOCASE");}
    public void setRouteClient(long route,long client,int position,int caixa,int tela25,int tela30){
        if(caixa<0||tela25<0||tela30<0)throw new IllegalArgumentException("Quantidade negativa");
        exec("INSERT OR REPLACE INTO route_clients(route,client,position,caixa,tela25,tela30) VALUES(?,?,?,?,?,?)",route,client,position,caixa,tela25,tela30);
    }
    public void removeRouteClient(long route,long client){exec("DELETE FROM route_clients WHERE route=? AND client=?",route,client);}
    public List<JSONObject> routeClients(long route){return rows("SELECT rc.*,c.name,c.address,c.note,c.lat,c.lon FROM route_clients rc JOIN clients c ON c.id=rc.client WHERE rc.route=? AND c.archived=0 ORDER BY rc.position,rc.id",""+route);}
    public synchronized long startTripFromRoute(long route,String name){return startTripFromRoute(route,name,false);}
    /**
     * Cria a saída a partir da rota habitual.
     * reverse=false segue a fábrica para a última parada; reverse=true começa na última e volta para a fábrica.
     */
    public synchronized long startTripFromRoute(long route,String name,boolean reverse){
        if(openTrip()!=0)throw new IllegalStateException("Finalize o percurso aberto antes de iniciar outro");
        long trip=createTrip(name);
        exec("UPDATE trips SET route=?,containers=? WHERE id=?",route,joinContainers(routeContainers(route)),trip);
        List<JSONObject> clients=new ArrayList<>(routeClients(route));
        if(reverse)Collections.reverse(clients);
        for(JSONObject rc:clients)addStop(trip,rc.optLong("client"));
        return trip;
    }
    public List<JSONObject> activeClients(){
        return rows("SELECT * FROM clients WHERE archived=0 ORDER BY name COLLATE NOCASE,id");
    }
    public synchronized void archiveClient(long client){
        SQLiteDatabase db=getWritableDatabase();
        db.beginTransaction();
        try{
            exec("UPDATE clients SET archived=1 WHERE id=?",client);
            exec("DELETE FROM route_clients WHERE client=?",client);
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
    }
    public synchronized long saveSelection(long current,long route,String name,Set<Long> selected){
        if(selected.isEmpty())throw new IllegalArgumentException("Selecione pelo menos um cliente.");
        SQLiteDatabase db=getWritableDatabase();
        db.beginTransaction();
        try{
            if(current==0){
                if(openTrip()!=0)throw new IllegalStateException("Já existe uma saída aberta.");
                current=createTrip(name);
                if(route!=0)exec("UPDATE trips SET route=?,containers=? WHERE id=?",route,joinContainers(routeContainers(route)),current);
            }
            JSONObject t=trip(current);
            if(t==null||"done".equals(t.optString("state")))throw new IllegalStateException("A saída está encerrada.");
            for(JSONObject stop:stops(current)){
                long client=stop.optLong("client");
                if(selected.contains(client))continue;
                if(stop.optLong("visit_start")>0||stop.optLong("delivered")>0||
                    !"pending".equals(stop.optString("status"))||stop.optLong("stopped_at")>0||
                    !stop.optString("payment_method").isEmpty()||!stop.optString("delivery_note").isEmpty()||
                    !visitMovements(current,client).isEmpty()||invoice(current,client)!=null)
                    throw new IllegalStateException("Mantenha "+stop.optString("name")+" selecionado: já há registros nesta parada.");
                exec("DELETE FROM stops WHERE id=?",stop.optLong("id"));
            }
            for(long client:selected)addStop(current,client);
            db.setTransactionSuccessful();
            return current;
        }finally{db.endTransaction();}
    }
    /** Grava a ordem das paradas a partir da lista de clientes, na sequência informada. */
    public synchronized boolean orderPendingByDistance(long trip,double lat,double lon){
        List<JSONObject> pending=rows("SELECT s.id,s.position,c.lat,c.lon FROM stops s JOIN clients c ON c.id=s.client "+
            "WHERE s.trip=? AND s.delivered=0 AND s.status='pending' ORDER BY s.position,s.id",String.valueOf(trip));
        List<JSONObject> sorted=new ArrayList<>(pending);
        sorted.sort(Comparator.comparingDouble(s->s.optDouble("lat")==0&&s.optDouble("lon")==0?Double.POSITIVE_INFINITY:RoutePlanner.km(lat,lon,s.optDouble("lat"),s.optDouble("lon"))));
        if(sorted.equals(pending))return false;
        SQLiteDatabase db=getWritableDatabase();
        db.beginTransaction();
        try{
            for(int i=0;i<sorted.size();i++){
                if(sorted.get(i)!=pending.get(i))exec("UPDATE stops SET position=? WHERE id=?",
                    pending.get(i).optInt("position"),sorted.get(i).optLong("id"));
            }
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
        return true;
    }
    public synchronized void setStopOrder(long trip,List<Long> clientsInOrder){
        for(int i=0;i<clientsInOrder.size();i++)exec("UPDATE stops SET position=? WHERE trip=? AND client=?",i+1,trip,clientsInOrder.get(i));
    }
    /** Primeiro e último cliente da saída, para mostrar o sentido escolhido. */
    public String[] tripEnds(long trip){
        List<JSONObject> stops=stops(trip);
        if(stops.isEmpty())return new String[]{"",""};
        return new String[]{stops.get(0).optString("name"),stops.get(stops.size()-1).optString("name")};
    }
    public synchronized long saveTripAsRoute(long trip,String name){
        long source=0;JSONObject t=trip(trip);if(t!=null)source=t.optLong("route");
        long route=saveRoute(name,"");
        int position=1;
        for(JSONObject s:stops(trip)){
            List<JSONObject> q=source==0?List.of():rows("SELECT * FROM route_clients WHERE route=? AND client=?",""+source,""+s.optLong("client"));
            JSONObject o=q.isEmpty()?null:q.get(0);
            setRouteClient(route,s.optLong("client"),position++,o==null?0:o.optInt("caixa"),o==null?0:o.optInt("tela25"),o==null?0:o.optInt("tela30"));
        }
        return route;
    }

    // ---------- movimentações de embalagens ----------
    public synchronized void addMovement(long trip,long client,String container,String kind,int qty,String note){
        Containers.check(container);Containers.checkKind(kind);
        exec("INSERT INTO movements(trip,client,container,kind,qty,time,note) VALUES(?,?,?,?,?,?,?)",trip,client,container,kind,qty,System.currentTimeMillis(),note);
    }
    public synchronized long saveVisit(long trip,long client,int caixaOut,int t25Out,int t30Out,int caixaBack,int t25Back,int t30Back,int caixaLoaded,int t25Loaded,int t30Loaded,String note,boolean invoice,String status){
        Containers.checkStatus(status);
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try{
            long now=System.currentTimeMillis();
            List<JSONObject> found=rows("SELECT id,delivered FROM stops WHERE trip=? AND client=?",""+trip,""+client);
            if(found.isEmpty()){addStop(trip,client);found=rows("SELECT id,delivered FROM stops WHERE trip=? AND client=?",""+trip,""+client);}
            if(found.isEmpty())throw new IllegalStateException("Não foi possível registrar a parada");
            long stopId=found.get(0).optLong("id");
            long previous=found.get(0).optLong("delivered");
            db.delete("movements","trip=? AND client=? AND kind IN ('left','collected','loaded')",new String[]{""+trip,""+client});
            int[] out={caixaOut,t25Out,t30Out},back={caixaBack,t25Back,t30Back},load={caixaLoaded,t25Loaded,t30Loaded};
            for(int i=0;i<3;i++){
                String container=Containers.ALL.get(i);
                if(out[i]!=0 || back[i]!=0 || load[i]!=0){
                    if(out[i]!=0)addMovement(trip,client,container,"left",out[i],note);
                    if(back[i]!=0)addMovement(trip,client,container,"collected",back[i],note);
                    if(load[i]!=0)addMovement(trip,client,container,"loaded",load[i],note);
                }
            }
            boolean delivered=status.equals("done")||status.equals("partial");
            long stamp=delivered?(previous>0?previous:now):0;
            db.update("stops",values("delivered",stamp,"delivery_note",note.trim(),"invoice",invoice?1:0,"status",status,"stopped_at",now),"id=?",new String[]{""+stopId});
            db.setTransactionSuccessful();
            return stopId;
        }finally{db.endTransaction();}
    }
    public synchronized void saveDriverVisit(long trip,long client,int[] left,int[] collected,int[] loaded,
            String note,boolean invoice,String status,String method,boolean paid,String missing,String returned,long cash,int nightTrays){
        SQLiteDatabase db=getWritableDatabase();
        db.beginTransaction();
        try{
            long id=saveVisit(trip,client,left[0],left[1],left[2],collected[0],collected[1],collected[2],
                loaded[0],loaded[1],loaded[2],note,invoice,status);
            saveStopDetails(id,note,method,paid);
            exec("UPDATE stops SET missing_items=?,returned_items=?,cash_cents=?,night_trays=?,visit_end=CASE WHEN visit_start>0 AND visit_end=0 THEN MAX(visit_start,?) ELSE visit_end END WHERE id=?",missing.trim(),returned.trim(),cash,nightTrays,System.currentTimeMillis(),id);
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
    }
    public synchronized void setStopStatus(long trip,long client,String status,String note){
        Containers.checkStatus(status);
        addStop(trip,client);
        exec("UPDATE stops SET status=?,stopped_at=?,visit_end=CASE WHEN visit_start>0 AND visit_end=0 THEN MAX(visit_start,?) ELSE visit_end END WHERE trip=? AND client=?",status,System.currentTimeMillis(),System.currentTimeMillis(),trip,client);
        if(!note.trim().isEmpty())exec("UPDATE stops SET delivery_note=? WHERE trip=? AND client=?",note.trim(),trip,client);
    }
    public List<JSONObject> visitMovements(long trip,long client){return rows("SELECT * FROM movements WHERE trip=? AND client=? ORDER BY id",""+trip,""+client);}
    public List<JSONObject> movements(long client,int limit){return rows("SELECT m.*,t.name AS trip_name FROM movements m LEFT JOIN trips t ON t.id=m.trip WHERE m.client=? ORDER BY m.time DESC,m.id DESC LIMIT ?",""+client,""+limit);}
    private long[] parts(long client,String container){
        List<JSONObject> a=rows("SELECT COALESCE(SUM(CASE WHEN kind='opening' THEN qty ELSE 0 END),0)o,COALESCE(SUM(CASE WHEN kind='left' THEN qty ELSE 0 END),0)l,COALESCE(SUM(CASE WHEN kind='collected' THEN qty ELSE 0 END),0)c,COALESCE(SUM(CASE WHEN kind='adjust' THEN qty ELSE 0 END),0)a,(SELECT COUNT(*) FROM movements WHERE client=? AND container=?)n FROM movements WHERE client=? AND container=?",""+client,container,""+client,container);
        JSONObject r=a.get(0);
        return new long[]{r.optLong("o"),r.optLong("l"),r.optLong("c"),r.optLong("a"),r.optLong("n")};
    }
    /** Saldo por tipo de embalagem. known=false quando ainda não há nenhuma movimentação: não assumir zero. */
    public List<JSONObject> balances(long client){
        List<JSONObject> out=new ArrayList<>();
        for(String container:Containers.ALL){
            long[] p=parts(client,container);
            int calculated=Containers.balance((int)p[0],(int)p[1],(int)p[2],(int)p[3]);
            JSONObject o=new JSONObject();
            try{
                o.put("container",container).put("opening",p[0]).put("left",p[1]).put("collected",p[2]).put("adjust",p[3]).put("balance",calculated).put("known",p[4]>0);
                List<JSONObject> counted=rows("SELECT qty,time FROM movements WHERE client=? AND container=? AND kind='counted' ORDER BY time DESC,id DESC LIMIT 1",""+client,container);
                if(!counted.isEmpty())o.put("counted",counted.get(0).optLong("qty")).put("counted_at",counted.get(0).optLong("time"));
            }catch(JSONException e){throw new IllegalStateException(e);}
            out.add(o);
        }
        return out;
    }
    /** Endereço completo obtido a partir das coordenadas, guardado para funcionar sem internet. */
    public void setAddress(long client,String address){exec("UPDATE clients SET address=? WHERE id=?",address.trim(),client);}
    public void setOpening(long client,String container,int quantity,String note){
        Containers.check(container);
        addMovement(0,client,container,"opening",quantity,note);
    }
    /** Conferência física: guarda a contagem e um ajuste com o motivo, sem apagar o histórico. */
    public synchronized String confirmCount(long client,String container,int counted,String note){
        Containers.check(container);
        long[] p=parts(client,container);
        int calculated=Containers.balance((int)p[0],(int)p[1],(int)p[2],(int)p[3]);
        String reason=note.trim().isEmpty()?"Conferência no cliente":note.trim();
        addMovement(0,client,container,"counted",counted,reason);
        int delta=counted-calculated;
        if(delta!=0)addMovement(0,client,container,"adjust",delta,"Ajuste de conferência ("+calculated+" → "+counted+")");
        return Containers.divergence(container,calculated,counted);
    }
    public synchronized void saveLoad(long trip,long client,int caixa,int tela25,int tela30){
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try{
            db.delete("movements","trip=? AND client=? AND kind='loaded'",new String[]{""+trip,""+client});
            exec("UPDATE stops SET load_confirmed=1 WHERE trip=? AND client=?",trip,client);
            int[] v={caixa,tela25,tela30};
            for(int i=0;i<3;i++)if(v[i]!=0)addMovement(trip,client,Containers.ALL.get(i),"loaded",v[i],"");
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
    }
    public List<JSONObject> totalsSince(long since){
        return rows("SELECT container,COALESCE(SUM(CASE WHEN kind='loaded' THEN qty ELSE 0 END),0)loaded,COALESCE(SUM(CASE WHEN kind='left' THEN qty ELSE 0 END),0)delivered,COALESCE(SUM(CASE WHEN kind='collected' THEN qty ELSE 0 END),0)collected FROM movements WHERE trip IN (SELECT id FROM trips WHERE started>=?) GROUP BY container",""+since);
    }
    public List<JSONObject> tripLoad(long trip){
        return rows("SELECT client,container,COALESCE(SUM(CASE WHEN kind='loaded' THEN qty ELSE 0 END),0)loaded,COALESCE(SUM(CASE WHEN kind='left' THEN qty ELSE 0 END),0)delivered,COALESCE(SUM(CASE WHEN kind='collected' THEN qty ELSE 0 END),0)collected FROM movements WHERE trip=? GROUP BY client,container",""+trip);
    }
    public List<JSONObject> tripTotals(long trip){
        return rows("SELECT container,COALESCE(SUM(CASE WHEN kind='loaded' THEN qty ELSE 0 END),0)loaded,COALESCE(SUM(CASE WHEN kind='left' THEN qty ELSE 0 END),0)delivered,COALESCE(SUM(CASE WHEN kind='collected' THEN qty ELSE 0 END),0)collected FROM movements WHERE trip=? GROUP BY container",""+trip);
    }
    public long invoiceCount(long trip){List<JSONObject> a=rows("SELECT COUNT(*) n FROM stops WHERE trip=? AND invoice>0",""+trip);return a.isEmpty()?0:a.get(0).optLong("n");}
    public List<JSONObject> returns(){return rows("SELECT s.id,s.client,s.trip,s.status,s.delivery_note,c.name AS client_name,t.name AS trip_name,t.started FROM stops s JOIN clients c ON c.id=s.client JOIN trips t ON t.id=s.trip WHERE s.status IN ('later','closed','failed','partial') ORDER BY t.started DESC,s.position");}

    /** Renomeia uma saída sem tocar nos pontos, entregas ou pagamentos. */
    public synchronized void renameTrip(long id,String name){
        String clean=name==null?"":name.trim();
        if(clean.isEmpty())throw new IllegalArgumentException("Informe um nome");
        exec("UPDATE trips SET name=? WHERE id=?",clean,id);
    }
    /** Apaga a saída e tudo que pertence a ela: rastro, paradas e movimentações ligadas. */
    public synchronized void deleteTrip(long id){
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try{
            String key=""+id;
            db.delete("movements","trip=?",new String[]{key});
            db.delete("stops","trip=?",new String[]{key});
            db.delete("points","trip=?",new String[]{key});
            db.delete("trips","id=?",new String[]{key});
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
    }
    /** Renomeia a rota habitual (modelo). O nome é único entre as rotas. */
    public synchronized void renameRoute(long id,String name){
        String clean=name==null?"":name.trim();
        if(clean.isEmpty())throw new IllegalArgumentException("Informe um nome");
        List<JSONObject> same=rows("SELECT id FROM routes WHERE name=? AND id!=?",""+clean,""+id);
        if(!same.isEmpty())throw new IllegalArgumentException("Já existe uma rota com esse nome");
        exec("UPDATE routes SET name=? WHERE id=?",clean,id);
    }
    /** Apaga a rota habitual e a lista de clientes dela. As saídas já feitas continuam no histórico. */
    public synchronized void deleteRoute(long id){
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try{
            String key=""+id;
            db.delete("route_clients","route=?",new String[]{key});
            db.delete("routes","id=?",new String[]{key});
            db.execSQL("UPDATE trips SET route=0 WHERE route=?",new Object[]{id});
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
    }    /** Fotografia da parada e das movimentações desta visita, para poder desfazer. */
    public JSONObject visitState(long trip,long client){
        JSONObject state=new JSONObject();
        try{
            JSONObject stop=stop(trip,client);
            state.put("stop",stop==null?new JSONObject():stop);
            state.put("movements",new JSONArray(rows("SELECT * FROM movements WHERE trip=? AND client=? AND kind IN ('left','collected','loaded')",""+trip,""+client)));
        }catch(JSONException e){
            throw new IllegalStateException(e);
        }
        return state;
    }
    /** Volta a parada e as embalagens ao estado anterior, apagando o que a confirmação gravou. */
    public synchronized void undoVisit(long trip,long client,JSONObject state){
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try{
            String[] key=new String[]{""+trip,""+client};
            db.delete("movements","trip=? AND client=? AND kind IN ('left','collected','loaded')",key);
            JSONArray movements=state.optJSONArray("movements");
            for(int i=0;movements!=null&&i<movements.length();i++){
                JSONObject movement=movements.getJSONObject(i);
                db.insertOrThrow("movements",null,values("trip",trip,"client",client,
                    "container",movement.optString("container"),"kind",movement.optString("kind"),
                    "qty",movement.optInt("qty"),"time",movement.optLong("time"),"note",movement.optString("note")));
            }
            JSONObject stop=state.optJSONObject("stop");
            if(stop!=null&&stop.has("id")&&stop.optLong("id")>0){
                db.update("stops",values(
                    "delivered",stop.optLong("delivered"),
                    "status",stop.optString("status","pending"),
                    "invoice",stop.optLong("invoice"),
                    "stopped_at",stop.optLong("stopped_at"),
                    "delivery_note",stop.optString("delivery_note",""),
                    "payment_method",stop.optString("payment_method",""),
                    "paid_at",stop.optLong("paid_at"),
                    "missing_items",stop.optString("missing_items"),"returned_items",stop.optString("returned_items"),"cash_cents",stop.optLong("cash_cents"),
                    "visit_start",stop.optLong("visit_start"),"visit_end",stop.optLong("visit_end"),"night_trays",stop.optInt("night_trays",-1)),"id=?",new String[]{""+stop.optLong("id")});
            }
            db.setTransactionSuccessful();
        }catch(JSONException e){
            throw new IllegalStateException(e);
        }finally{
            db.endTransaction();
        }
    }
    /** Cria ou substitui a conferência da nota deste cliente nesta saída. */
    public synchronized long saveInvoice(long trip,long client,String number,java.util.List<InvoiceParser.Item> items){
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try{
            List<JSONObject> found=rows("SELECT id FROM invoices WHERE trip=? AND client=?",""+trip,""+client);
            long invoice;
            if(found.isEmpty()){
                invoice=insert("invoices",values("trip",trip,"client",client,"number",number==null?"":number.trim(),"signature","","signed_at",0,"created_at",System.currentTimeMillis()));
            }else{
                invoice=found.get(0).optLong("id");
                db.update("invoices",values("number",number==null?"":number.trim()),"id=?",new String[]{""+invoice});
                db.delete("invoice_items","invoice=?",new String[]{""+invoice});
            }
            for(int i=0;i<items.size();i++){
                InvoiceParser.Item item=items.get(i);
                db.insert("invoice_items",null,values("invoice",invoice,"position",i+1,"description",item.description(),"qty",item.qty(),"unit_cents",item.unitCents(),"delivered",item.qty()));
                registerProduct(item.description());
            }
            db.setTransactionSuccessful();
            return invoice;
        }finally{db.endTransaction();}
    }
    /** Cadastra o produto da nota se ele ainda não existe no catálogo. */
    public void registerProduct(String name){
        String clean=name==null?"":name.trim().replaceAll("\\s+"," ");
        if(clean.isEmpty())return;
        String key=productKey(clean);
        for(JSONObject existing:productCatalog())if(productKey(existing.optString("name")).equals(key))return;
        exec("INSERT OR IGNORE INTO products(name) VALUES(?)",clean);
    }
    /** Compara produtos sem diferenciar acento nem maiúscula. */
    static String productKey(String name){
        String plain=java.text.Normalizer.normalize(name==null?"":name,java.text.Normalizer.Form.NFD)
            .replaceAll("\\p{M}","").trim().replaceAll("\\s+"," ");
        return plain.toLowerCase(new Locale("pt","BR"));
    }
    /** Catálogo de produtos que já apareceram em alguma nota. */
    public List<JSONObject> productCatalog(){return rows("SELECT * FROM products ORDER BY name COLLATE NOCASE");}
    public void setInvoiceConference(long invoice,long at){exec("UPDATE invoices SET conference_at=? WHERE id=?",at,invoice);}
    /** Resumo da conferência para o relatório do cliente; vazio quando ainda não foi conferida. */
    public synchronized JSONObject visitReport(long trip,long client){
        String[] keys={String.valueOf(trip),String.valueOf(client)};
        List<JSONObject> visits=rows("SELECT s.*,c.night_pickup,c.name,c.note FROM stops s JOIN clients c ON c.id=s.client WHERE s.trip=? AND s.client=?",keys);
        if(visits.isEmpty())return null;
        JSONObject visit=visits.get(0);
        try{
            visit.put("embalagens",new JSONArray(rows("SELECT container,kind,SUM(qty) AS qty FROM movements WHERE trip=? AND client=? AND kind IN ('left','collected') GROUP BY container,kind ORDER BY container,kind",keys)));
        }catch(JSONException e){throw new IllegalStateException(e);}
        return visit;
    }
    public String invoiceSummary(long trip,long client){
        JSONObject invoice=invoice(trip,client);
        if(invoice==null||invoice.optLong("conference_at")==0)return "";
        int missing=0;long missingCents=0;
        for(JSONObject row:invoiceItems(invoice.optLong("id"))){
            int delivered=row.optInt("delivered");
            int qty=row.optInt("qty");
            if(delivered<qty){missing+=qty-delivered;missingCents+=(long)(qty-delivered)*row.optLong("unit_cents");}
        }
        if(missing==0)return "Conferência: tudo entregue";
        return "Conferência: "+(missing==1?"1 item a menos":missing+" itens a menos")+" • "+InvoiceParser.money(missingCents)+" a menos";
    }
    public JSONObject invoice(long trip,long client){List<JSONObject> a=rows("SELECT * FROM invoices WHERE trip=? AND client=?",""+trip,""+client);return a.isEmpty()?null:a.get(0);}
    public List<JSONObject> invoiceItems(long invoice){return rows("SELECT * FROM invoice_items WHERE invoice=? ORDER BY position,id",""+invoice);}
    public void setInvoiceItemDelivered(long id,int delivered){exec("UPDATE invoice_items SET delivered=? WHERE id=?",Math.max(0,delivered),id);}
    public void setInvoiceSignature(long invoice,String file,long signedAt){exec("UPDATE invoices SET signature=?,signed_at=? WHERE id=?",file==null?"":file,signedAt,invoice);}
    public synchronized void deleteInvoice(long trip,long client){
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try{
            for(JSONObject o:rows("SELECT id FROM invoices WHERE trip=? AND client=?",""+trip,""+client))db.delete("invoice_items","invoice=?",new String[]{""+o.optLong("id")});
            db.delete("invoices","trip=? AND client=?",new String[]{""+trip,""+client});
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
    }
    public synchronized String backup() throws JSONException{
        JSONObject o=new JSONObject().put("format","rota-em-maos").put("version",14);
        SQLiteDatabase db=getReadableDatabase();db.beginTransaction();
        try{for(String t:BACKUP)o.put(t,new JSONArray(rows("SELECT * FROM "+t+" ORDER BY id")));db.setTransactionSuccessful();}
        finally{db.endTransaction();} return o.toString(2);
    }
    public synchronized JSONObject validated(String json) throws JSONException{
        JSONObject o=new JSONObject(json);
        int version=o.optInt("version");
        if(!"rota-em-maos".equals(o.optString("format"))||version<1||version>14)throw new JSONException("Formato de backup inválido");
        // tabelas criadas depois da versão do arquivo vêm vazias, nunca como erro de importação
        for(String t:new String[]{"routes","route_clients","movements","invoices","invoice_items","products"})if(!o.has(t))o.put(t,new JSONArray());
        if(version<4){
            o.put("routes",new JSONArray()).put("route_clients",new JSONArray()).put("movements",new JSONArray());
            for(int i=0;i<o.getJSONArray("trips").length();i++)o.getJSONArray("trips").getJSONObject(i).put("route",0);
            for(int i=0;i<o.getJSONArray("stops").length();i++)o.getJSONArray("stops").getJSONObject(i).put("invoice",0).put("status","pending");
        }
        if(version<5){
            for(String t:new String[]{"trips","routes","route_clients"})if(o.has(t))for(int i=0;i<o.getJSONArray(t).length();i++)o.getJSONArray(t).getJSONObject(i).put("containers",ALL_CONTAINERS);
            if(!o.has("routes"))o.put("routes",new JSONArray());
            if(!o.has("route_clients"))o.put("route_clients",new JSONArray());
            if(!o.has("movements"))o.put("movements",new JSONArray());
            if(!o.has("invoices"))o.put("invoices",new JSONArray());
            if(!o.has("invoice_items"))o.put("invoice_items",new JSONArray());
        }
        for(String t:BACKUP){JSONArray a=o.getJSONArray(t);for(int i=0;i<a.length();i++){
            JSONObject r=a.getJSONObject(i);
            if(t.equals("clients")&&version<6){r.put("address","");}
            if(t.equals("invoices")&&version<8){r.put("conference_at",0);}
            if(t.equals("stops")&&version<2){r.put("delivery_note","").put("payment_method","").put("paid_at",0);}            if(t.equals("stops")&&version<3){r.put("stopped_at",0);}
            if(t.equals("stops")&&version<9){
                r.put("missing_items","").put("cash_cents",0).put("night_trays",-1);
            }
            if(t.equals("stops")&&version<14)r.put("returned_items","").put("load_confirmed",0);
            if(t.equals("clients")&&version<13)r.put("night_pickup",0);
            if(t.equals("clients")&&version<12)r.put("directory_id","");
            if(t.equals("clients")&&version<11)r.put("archived",0);
            if(t.equals("stops")&&version<10)r.put("visit_start",0).put("visit_end",0);
            for(String k:SCHEMA.get(t))if(!r.has(k)||r.isNull(k))throw new JSONException("Campo ausente: "+k);
            if(t.equals("stops")){
                if(!(r.get("delivery_note") instanceof String)||!(r.get("payment_method") instanceof String))throw new JSONException("Texto de pagamento inválido");
                if(!List.of("","Não pagou","Dinheiro","PIX","Boleto").contains(r.getString("payment_method")))throw new JSONException("Forma de pagamento inválida");
                if(r.getLong("paid_at")<0||(r.getLong("paid_at")>0&&List.of("","Não pagou").contains(r.getString("payment_method"))))throw new JSONException("Pagamento inválido");
                if(!List.of(0,1).contains(r.getInt("load_confirmed")) || !(r.get("missing_items") instanceof String)||!(r.get("returned_items") instanceof String)
                    || !(r.get("cash_cents") instanceof Number cash) || cash.doubleValue()!=cash.longValue()
                    || cash.longValue()<0 || (cash.longValue()>0&&(!"Dinheiro".equals(r.getString("payment_method"))||r.getLong("paid_at")==0))
                    || !(r.get("night_trays") instanceof Number night) || !List.of(-1.0,0.0,1.0).contains(night.doubleValue()))
                    throw new JSONException("Registro do motorista inválido");
                if(!Containers.STATUS.contains(r.getString("status")))throw new JSONException("Situação inválida");
            }
            if(t.equals("movements")){Containers.check(r.getString("container"));Containers.checkKind(r.getString("kind"));}
            if(t.equals("route_clients")&&(r.getInt("caixa")<0||r.getInt("tela25")<0||r.getInt("tela30")<0))throw new JSONException("Quantidade negativa");
            if(r.getLong("id")<=0)throw new JSONException("Identificador inválido");
            if(r.has("lat")&&!TrackRules.validCoordinate(r.getDouble("lat"),r.getDouble("lon")))throw new JSONException("Coordenada inválida");
            if(t.equals("trips")&&!List.of("planned","active","interrupted","done").contains(r.getString("state")))throw new JSONException("Estado inválido");
        }}
        return o;
    }
    public static String summary(JSONObject o) throws JSONException{
        return count(o,"clients","cliente","clientes")+", "+count(o,"trips","percurso","percursos")+", "+count(o,"points","ponto","pontos")+", "+count(o,"stops","entrega","entregas")+" e "+count(o,"movements","movimentação","movimentações");
    }
    private static String count(JSONObject o,String table,String one,String many) throws JSONException{
        int n=o.getJSONArray(table).length();return n+" "+(n==1?one:many);
    }
    public synchronized void restore(String json) throws JSONException{replace(validated(json));}
    public synchronized void replace(JSONObject o) throws JSONException{
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try{
            for(String t:new String[]{"invoice_items","invoices","movements","route_clients","stops","points","routes","clients","trips","products"})db.delete(t,null,null);
            for(String t:BACKUP){JSONArray a=o.getJSONArray(t);for(int i=0;i<a.length();i++){
                JSONObject r=a.getJSONObject(i); ContentValues v=new ContentValues();
                for(String k:SCHEMA.get(t)){Object x=r.get(k);if(x instanceof Number n){if(k.equals("lat")||k.equals("lon")||k.equals("accuracy"))v.put(k,n.doubleValue());else v.put(k,n.longValue());}else v.put(k,x.toString());}
                db.insertOrThrow(t,null,v);
            }}
            db.execSQL("UPDATE trips SET state='interrupted' WHERE state='active'");
            try(Cursor c=db.rawQuery("PRAGMA foreign_key_check",null)){if(c.moveToFirst())throw new JSONException("Referências inválidas");}
            if(rows("SELECT id FROM trips WHERE state!='done'").size()>1)throw new JSONException("Mais de um percurso aberto");
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
    }
    private static final Map<String,String[]> SCHEMA=Map.of(
        "clients",new String[]{"id","name","note","lat","lon","address","archived","directory_id","night_pickup"},
        "trips",new String[]{"id","name","state","started","ended","route","containers"},
        "points",new String[]{"id","trip","lat","lon","time","accuracy","segment"},
        "stops",new String[]{"id","trip","client","position","delivered","delivery_note","payment_method","paid_at","stopped_at","invoice","status","missing_items","returned_items","load_confirmed","cash_cents","night_trays","visit_start","visit_end"},
        "routes",new String[]{"id","name","note","containers"},
        "route_clients",new String[]{"id","route","client","position","caixa","tela25","tela30"},
        "movements",new String[]{"id","trip","client","container","kind","qty","time","note"},
        "invoices",new String[]{"id","trip","client","number","signature","signed_at","created_at","conference_at"},
        "invoice_items",new String[]{"id","invoice","position","description","qty","unit_cents","delivered"},
        "products",new String[]{"id","name"});
}
