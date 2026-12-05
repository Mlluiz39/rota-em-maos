package br.com.mlluiz.rota;
import android.content.Context;
import android.graphics.Color;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.pdmodel.*;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import com.tom_roush.pdfbox.pdmodel.font.*;
import org.json.JSONObject;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;

/**
 * Relatório consolidado de entregas no formato do modelo em pdf/:
 * cabeçalho "SAINTDENI ROTAS" + linha "Relatório consolidado de entregas • <escopo> • <data>",
 * um cartão por cliente (faixa cinza com o nome, pagamento à direita, Entrega, Obs. do cliente,
 * Obs. da entrega) e rodapé com data e número da página.
 */
public final class DeliveryPdf {
 private DeliveryPdf(){}
 private static final float MARGIN=42.52f, CARD_W=510.24f, CARD_INSET=6f;
 private static final float BAND_H=18f, LINE_GAP=12f, CARD_GAP=8f;
 private static final float FOOTER_TOP=842f-28.35f;
 private static final float CONTENT_BOTTOM=842f-60f;

 public static File create(Context context,String title,List<JSONObject> stops) throws IOException {
  File dir=new File(context.getCacheDir(),"reports");if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Não foi possível criar o relatório");
  long limit=System.currentTimeMillis()-24*60*60*1000L;File[] previous=dir.listFiles();if(previous!=null)for(File f:previous)if(f.isFile()&&f.lastModified()<limit)f.delete();
  File out=File.createTempFile("relatorio-entregas-",".pdf",dir);
  try{write(context,out,title,stops);return out;}catch(IOException|RuntimeException e){out.delete();throw e;}
 }

 public static void write(Context context,File file,String title,List<JSONObject> stops) throws IOException {
  PDFBoxResourceLoader.init(context.getApplicationContext());
  try(PDDocument doc=new PDDocument()){
   PDType0Font normal,bold;
   try(InputStream in=context.getAssets().open("fonts/DejaVuSans.ttf")){normal=PDType0Font.load(doc,in,true);}
   try(InputStream in=context.getAssets().open("fonts/DejaVuSans-Bold.ttf")){bold=PDType0Font.load(doc,in,true);}
   String today=shortDate(System.currentTimeMillis());
   try(Layout layout=new Layout(doc,normal,bold,today)){
    layout.header(title);
    if(stops.isEmpty())layout.text("Nenhum cliente neste relatório.",9.5f,false,Color.BLACK);
    for(int i=0;i<stops.size();i++)layout.card(i+1,stops.get(i));
    layout.disclaimer();
   }
   doc.save(file);
  }
 }

 /** Relatório do dia: todas as saídas em um PDF, uma seção por saída, mesmo cartão do modelo. */
 public static File createDay(Context context,String dayLabel,List<JSONObject> trips) throws IOException {
  File dir=new File(context.getCacheDir(),"reports");if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Não foi possível criar o relatório");
  long limit=System.currentTimeMillis()-24*60*60*1000L;File[] previous=dir.listFiles();if(previous!=null)for(File f:previous)if(f.isFile()&&f.lastModified()<limit)f.delete();
  File out=File.createTempFile("relatorio-dia-",".pdf",dir);
  try{writeDay(context,out,dayLabel,trips);return out;}catch(IOException|RuntimeException e){out.delete();throw e;}
 }

 public static void writeDay(Context context,File file,String dayLabel,List<JSONObject> trips) throws IOException {
  PDFBoxResourceLoader.init(context.getApplicationContext());
  try(PDDocument doc=new PDDocument()){
   PDType0Font normal,bold;
   try(InputStream in=context.getAssets().open("fonts/DejaVuSans.ttf")){normal=PDType0Font.load(doc,in,true);}
   try(InputStream in=context.getAssets().open("fonts/DejaVuSans-Bold.ttf")){bold=PDType0Font.load(doc,in,true);}
   try(Layout layout=new Layout(doc,normal,bold,dayLabel)){
    layout.header("");
    int clients=0;
    for(JSONObject trip:trips){
     org.json.JSONArray stops=trip.optJSONArray("stops");
     int n=stops==null?0:stops.length();clients+=n;
     layout.sectionTitle(trip.optString("name","Saída").toUpperCase(new Locale("pt","BR")),dayLabel+"   Saída "+time(trip.optLong("started",0)));
     if(n==0){layout.text("Nenhum cliente nesta saída.",9.5f,false,0xff7f7f7f);continue;}
     for(int i=0;i<n;i++){
      JSONObject s=stops.optJSONObject(i);if(s==null)continue;
      layout.card(i+1,s);
     }
    }
    if(clients==0)layout.text("Nenhuma entrega registrada neste dia.",9.5f,false,Color.BLACK);
    layout.disclaimer();
   }
   doc.save(file);
  }
 }

 static void appendVisit(PDDocument doc,PDFont normal,PDFont bold,JSONObject visit) throws IOException{
  try(Layout layout=new Layout(doc,normal,bold,shortDate(System.currentTimeMillis()))){
   layout.header("Visita do cliente");
   layout.card(1,visit);
  }
 }

 private static String time(long time){return new SimpleDateFormat("HH:mm",new Locale("pt","BR")).format(new Date(time));}
 private static String shortDate(long time){return new SimpleDateFormat("dd/MM/yyyy",new Locale("pt","BR")).format(new Date(time));}

 private static final class Layout implements Closeable {
  final PDDocument doc;final PDFont normal,bold;PDPageContentStream stream;float y;int number;final String footerDate;
  Layout(PDDocument d,PDFont n,PDFont b,String date) throws IOException{doc=d;normal=n;bold=b;footerDate=date;newPage();}
  void newPage() throws IOException{
   if(stream!=null)stream.close();
   PDPage page=new PDPage(PDRectangle.A4);doc.addPage(page);number++;
   stream=new PDPageContentStream(doc,page);
   draw("SaintDeni Rotas  •  Relatório consolidado de entregas  •  "+footerDate,MARGIN,FOOTER_TOP,8,false,0xff7f7f7f);
   drawRight("Página "+number,842f-42.52f,FOOTER_TOP,8,false,0xff7f7f7f);
   y=42f;
  }
  void draw(String s,float x,float top,float size,boolean strong,int color) throws IOException {
   stream.beginText();stream.setFont(strong?bold:normal,size);
   stream.setNonStrokingColor((color>>16)&255,(color>>8)&255,color&255);
   stream.newLineAtOffset(x,PDRectangle.A4.getHeight()-top);
   stream.showText(supported(s,strong?bold:normal));stream.endText();
  }
  void drawRight(String s,float rightX,float top,float size,boolean strong,int color) throws IOException {
   PDFont font=strong?bold:normal;String safe=supported(s,font);
   float w=font.getStringWidth(safe)/1000f*size;
   draw(safe,rightX-w,top,size,strong,color);
  }
  float width(String s,float size,boolean strong) throws IOException {
   PDFont font=strong?bold:normal;return font.getStringWidth(supported(s,font))/1000f*size;
  }
  void header(String scope) throws IOException {
   draw("SAINTDENI ROTAS",MARGIN+6,60,16,true,Color.BLACK);
   draw("Relatório consolidado de entregas"+(scope==null||scope.isEmpty()?"":"  •  "+scope)+"  •  "+footerDate,MARGIN+6,78,9,false,0xff7f7f7f);
   y=88;
  }
  void sectionTitle(String title,String subtitle) throws IOException {
   ensure(40);
   y+=10;
   draw(title,MARGIN,y,12,true,0xff1a1a1a);y+=15;
   draw(subtitle,MARGIN,y,9,false,0xff7f7f7f);y+=13;
  }
  void text(String s,float size,boolean strong,int color) throws IOException {
   ensure(size*1.6f);draw(s,MARGIN+6,y+size,size,strong,color);y+=size*1.5f;
  }
  void card(int index,JSONObject s) throws IOException {
   float size=9.5f;
   String name=index+". "+s.optString("name","Cliente");
   String method=s.optString("payment_method");
   boolean paid=s.optLong("paid_at")>0;
   String status=paid?"Pago":"Pendente";
   String methodText=method.isEmpty()?"Não informada":method;
   String entrega=s.optLong("delivered")>0?"concluída às "+time(s.optLong("delivered")):"pendente";
   String recorded=s.optString("status");
   if(!recorded.isEmpty()&&!recorded.equals("pending")&&!recorded.equals("done")){
    entrega=Containers.statusLabel(recorded);
    if(recorded.equals("partial")&&s.optLong("delivered")>0)entrega+=" às "+time(s.optLong("delivered"));
   }
   long stopped=s.optLong("stopped_at");
   String arrival=(stopped>0&&Math.abs(stopped-s.optLong("delivered"))>60000)?"   Chegada: "+time(stopped):"";
   List<String> clientLines=wrap("Obs. do cliente: ",s.optString("note"),size);
   List<String> observations=new ArrayList<>();
   String note=s.optString("delivery_note").trim();
   if(!note.isEmpty())observations.add(note);
   if(!s.optString("missing_items").isBlank())
    observations.add("Itens faltantes: "+s.optString("missing_items"));
   org.json.JSONArray shortages=s.optJSONArray("faltas_nota");
   for(int i=0;shortages!=null&&i<shortages.length();i++){
    JSONObject item=shortages.optJSONObject(i);
    observations.add("Faltou na nota: "+item.optInt("missing")+" × "+item.optString("description"));
   }
   if(s.optLong("cash_cents")>0)observations.add("Dinheiro recebido: "+InvoiceParser.money(s.optLong("cash_cents")));
   org.json.JSONArray movements=s.optJSONArray("embalagens");
   for(int i=0;movements!=null&&i<movements.length();i++){
    JSONObject m=movements.optJSONObject(i);
    if(m==null)continue;
    String action="left".equals(m.optString("kind"))?"Deixei":"Recolhi";
    observations.add(action+" "+m.optLong("qty")+" "+Containers.shortLabel(m.optString("container")));
   }
   if(s.optInt("night_trays",-1)>=0)observations.add("Recolheu telas da noite? "+(s.optInt("night_trays")==1?"Sim":"Não"));
   List<String> details=wrap("Obs. da entrega: ",String.join("\n",observations),size);
   String firstObservation=details.remove(0);
   float extra=s.optString("conference","").isEmpty()?0f:14f;
   float cardHeight=72f+extra+(clientLines.size()-1)*LINE_GAP;
   boolean fits=cardHeight+details.size()*LINE_GAP+CARD_GAP<=CONTENT_BOTTOM-42;
   if(fits)cardHeight+=details.size()*LINE_GAP;
   ensure(cardHeight+CARD_GAP);
   float top=y;
   stream.setNonStrokingColor(241,241,241);
   stream.addRect(MARGIN,PDRectangle.A4.getHeight()-top-BAND_H,CARD_W,BAND_H);stream.fill();
   draw(name,MARGIN+CARD_INSET,top+14,11,true,Color.BLACK);
   float payWidth=width(status+"  •  "+methodText,size,true);
   draw(status,MARGIN+CARD_W-CARD_INSET-payWidth,top+14,size,true,paid?0x1a7f37:0xb35900);
   draw("  •  "+methodText,MARGIN+CARD_W-CARD_INSET-payWidth+width(status,size,true),top+14,size,false,Color.BLACK);
   draw("Entrega:",MARGIN+CARD_INSET,top+30.5f,size,true,Color.BLACK);
   draw(" "+entrega+arrival,MARGIN+CARD_INSET+width("Entrega:",size,true),top+30.5f,size,false,Color.BLACK);
   String conference=s.optString("conference","");
   if(!conference.isEmpty()){
    float crowded=width("Entrega:",size,true)+width(" "+entrega+arrival,size,false);
    boolean nextLine=crowded>290;
    float conferenceTop=nextLine?top+42f:top+30.5f;
    if(nextLine){
     draw("Conferência:",MARGIN+CARD_INSET,conferenceTop,size,true,0xff333333);
     draw(" "+conference.substring("Conferência:".length()),MARGIN+CARD_INSET+width("Conferência:",size,true),conferenceTop,size,false,0xffb35900);
    }else{
     float x=MARGIN+CARD_INSET+crowded+16f;
     draw("Conferência:",x,conferenceTop,size,true,0xff333333);
     draw(" "+conference.substring("Conferência:".length()),x+width("Conferência:",size,true),conferenceTop,size,false,0xffb35900);
    }
   }
   float lineTop=top+48.5f;
   for(int i=0;i<clientLines.size();i++){
    if(i==0){draw("Obs. do cliente:",MARGIN+CARD_INSET,lineTop,size,true,Color.BLACK);
     draw(" "+clientLines.get(0),MARGIN+CARD_INSET+width("Obs. do cliente:",size,true),lineTop,size,false,Color.BLACK);}
    else draw(clientLines.get(i),MARGIN+CARD_INSET+width("Obs. do cliente:",size,true),lineTop,size,false,Color.BLACK);
    lineTop+=LINE_GAP;
   }
   lineTop+=6f;
   draw("Obs. da entrega:",MARGIN+CARD_INSET,lineTop,size,true,Color.BLACK);
   draw(" "+firstObservation,MARGIN+CARD_INSET+width("Obs. da entrega:",size,true),lineTop,size,false,Color.BLACK);
   lineTop+=LINE_GAP;
   if(fits)for(String detail:details){draw(detail,MARGIN+CARD_INSET,lineTop,size,false,Color.BLACK);lineTop+=LINE_GAP;}
   float left=MARGIN,right=MARGIN+CARD_W;
   float topY=PDRectangle.A4.getHeight()-top,bottom=PDRectangle.A4.getHeight()-top-cardHeight;
   stream.setStrokingColor(187,187,187);stream.setLineWidth(0.6f);
   stream.moveTo(left,topY);stream.lineTo(right,topY);stream.stroke();
   stream.moveTo(left,bottom);stream.lineTo(right,bottom);stream.stroke();
   stream.moveTo(left,bottom);stream.lineTo(left,topY);stream.stroke();
   stream.moveTo(right,bottom);stream.lineTo(right,topY);stream.stroke();
   y=top+cardHeight+CARD_GAP;
   if(!fits)for(String detail:details)text(detail,size,false,Color.BLACK);
  }
  void disclaimer() throws IOException {
   ensure(30);y+=6;
   draw("Informações registradas manualmente. Este relatório não é comprovante bancário nem nota fiscal.",MARGIN,y,8,false,0xff7f7f7f);
  }
  void ensure(float h) throws IOException{if(y+h>CONTENT_BOTTOM)newPage();}

  List<String> wrap(String label,String value,float size) throws IOException {
   String body=value==null||value.isBlank()?"Sem observações.":value.trim();
   List<String> out=new ArrayList<>();
   float firstMax=CARD_W-2*CARD_INSET-width(label,size,true);
   float otherMax=CARD_W-2*CARD_INSET-width("m",size,false)*3;
   String rest=body.replace("\r","");
   boolean first=true;
   for(String paragraph:rest.split("\n",-1)){
    String pending=supported(paragraph.trim(),normal);
    if(pending.isEmpty()){if(first){out.add("");first=false;}continue;}
    while(!pending.isEmpty()){
     float allowed=first?firstMax:otherMax;
     int count=0;float used=0;
     while(count<pending.length()){
      int endIndex=count+Character.charCount(pending.codePointAt(count));
      float next=normal.getStringWidth(pending.substring(count,endIndex))/1000f*size;
      if(used+next>allowed&&count>0)break;
      used+=next;count=endIndex;
     }
     if(count<pending.length()){int space=pending.lastIndexOf(' ',count);if(space>0)count=space;}
     out.add(pending.substring(0,count).stripLeading());
     pending=pending.substring(count).stripLeading();
     first=false;
    }
   }
   if(out.isEmpty())out.add("");
   return out;
  }

  String supported(String value,PDFont font) throws IOException{
   StringBuilder out=new StringBuilder();
   for(int i=0;i<value.length();){int cp=value.codePointAt(i);i+=Character.charCount(cp);String c=new String(Character.toChars(cp));
    try{font.encode(c);out.append(c);}catch(IllegalArgumentException e){out.append(String.format(Locale.ROOT,"[U+%04X]",cp));}
   }return out.toString();
  }
  @Override public void close() throws IOException{if(stream!=null){stream.close();stream=null;}}
 }
}
