package br.com.mlluiz.rota;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.text.InputType;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.math.BigDecimal;
import java.net.*;
import java.util.*;

final class ProductCatalog {
    private ProductCatalog(){}
    static String read(InputStream in) throws IOException {
        try(in;ByteArrayOutputStream bytes=new ByteArrayOutputStream()){
            byte[] buf=new byte[8192];int n;
            while((n=in.read(buf))!=-1){
                if(bytes.size()+n>2_000_000)throw new IOException("Catálogo muito grande");
                bytes.write(buf,0,n);
            }
            return bytes.toString("UTF-8");
        }
    }
    static void refresh(SharedPreferences prefs,boolean force) throws Exception {
        long now=System.currentTimeMillis();
        if(!force&&now-prefs.getLong("catalogTime",0)<3600000)return;
        String origin=prefs.getString("origin",""),key=prefs.getString("token","");
        URL url=new URL(OperationSync.endpoint(origin),"/api/produtos");
        HttpURLConnection c=(HttpURLConnection)url.openConnection();
        try{
            c.setInstanceFollowRedirects(false);c.setConnectTimeout(5000);c.setReadTimeout(5000);
            c.setRequestProperty("Authorization","Bearer "+key);
            if(c.getResponseCode()!=200)throw new IOException("Catálogo indisponível");
            String raw=read(c.getInputStream());JSONArray items=new JSONArray(raw);
            Set<Integer> codes=new HashSet<>();
            for(int i=0;i<items.length();i++){
                JSONObject p=items.getJSONObject(i);
                if(!codes.add(p.getInt("code"))||p.getString("name").trim().isEmpty()||p.getString("unit").trim().isEmpty())throw new IOException("Produto inválido");
            }
            if(key.equals(prefs.getString("token",""))&&origin.equals(prefs.getString("origin","")))
                prefs.edit().putString("catalog",raw).putLong("catalogTime",now).apply();
        }finally{c.disconnect();}
    }

    static void choose(Context ctx,TextView summary,boolean returned) throws Exception{
        String raw=ctx.getSharedPreferences("operation",Context.MODE_PRIVATE).getString("catalog",null);
        if(raw==null)raw=read(ctx.getAssets().open("catalogo.json"));
        JSONArray data=new JSONArray(raw);
        Map<String,JSONObject> choices=new LinkedHashMap<>();
        for(int i=0;i<data.length();i++){
            JSONObject p=data.getJSONObject(i);
            choices.put(p.getString("name")+" · "+p.getInt("code"),p);
        }
        LinearLayout box=new LinearLayout(ctx);box.setOrientation(LinearLayout.VERTICAL);
        SearchView search=new SearchView(ctx);search.setIconified(false);search.setQueryHint("Buscar nome ou código");box.addView(search);
        if(choices.isEmpty()){
            search.setVisibility(android.view.View.GONE);
            TextView empty=new TextView(ctx);
            empty.setText("Nenhum produto cadastrado no painel.");
            box.addView(empty);
        }
        ListView list=new ListView(ctx);
        ArrayAdapter<String> adapter=new ArrayAdapter<>(ctx,android.R.layout.simple_list_item_1,new ArrayList<>(choices.keySet()));
        list.setAdapter(adapter);box.addView(list);
        search.setOnQueryTextListener(new SearchView.OnQueryTextListener(){
            public boolean onQueryTextSubmit(String text){return false;}
            public boolean onQueryTextChange(String text){adapter.getFilter().filter(text);return true;}
        });
        AlertDialog.Builder builder=new AlertDialog.Builder(ctx).setTitle(returned?"Qual produto foi devolvido?":"Qual produto faltou?").setView(box).setNegativeButton("Voltar",null);
        if(summary.length()>0)builder.setNeutralButton(returned?"Editar devoluções":"Editar faltas",(d,w)->{
            String[] lines=summary.getText().toString().split("\n");
            boolean[] keep=new boolean[lines.length];Arrays.fill(keep,true);
            new AlertDialog.Builder(ctx).setTitle(returned?"Manter estas devoluções":"Manter estas faltas").setMultiChoiceItems(lines,keep,(v,i,on)->keep[i]=on)
                .setPositiveButton("Aplicar",(v,w2)->{
                    List<String> kept=new ArrayList<>();
                    for(int i=0;i<lines.length;i++)if(keep[i])kept.add(lines[i]);
                    summary.setText(String.join("\n",kept));
                }).setNegativeButton("Cancelar",null).show();
        });
        AlertDialog picker=builder.show();
        list.setOnItemClickListener((parent,view,index,id)->{
            JSONObject product=choices.get(adapter.getItem(index));
            picker.dismiss();
            quantity(ctx,summary,product,returned);
        });
    }
    private static void quantity(Context ctx,TextView summary,JSONObject product,boolean returned){
        String name=product.optString("name"),unit=product.optString("unit"),suffix=" [#"+product.optInt("code")+"]";
        List<String> lines=new ArrayList<>();
        if(summary.length()>0)Collections.addAll(lines,summary.getText().toString().split("\n"));
        EditText amount=new EditText(ctx);
        amount.setSingleLine(true);amount.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
        amount.setHint("Quantidade ("+unit+")");amount.setText("1");
        int match=-1;
        for(int i=0;i<lines.size();i++)if(lines.get(i).endsWith(suffix)){
            match=i;amount.setText(lines.get(i).split(" ",2)[0]);break;
        }
        final int at=match;amount.selectAll();
        AlertDialog dialog=new AlertDialog.Builder(ctx).setTitle(name).setMessage((returned?"Quantidade devolvida (":"Quantidade faltante (")+unit+")").setView(amount)
            .setPositiveButton("Confirmar",null).setNegativeButton("Cancelar",null).show();
        dialog.getButton(-1).setOnClickListener(v->{
            String input=amount.getText().toString().trim().replace(',','.');
            if(!input.matches("[0-9]{1,9}([.][0-9]{1,3})?")||new BigDecimal(input).signum()<=0){
                amount.setError("Informe uma quantidade maior que zero.");return;
            }
            String line=new BigDecimal(input).stripTrailingZeros().toPlainString().replace('.',',')+" "+unit+" × "+name+suffix;
            if(at>=0)lines.set(at,line);else lines.add(line);
            summary.setText(String.join("\n",lines));dialog.dismiss();
        });
    }
}
