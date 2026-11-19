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

/** Relatório compacto de entregas com layout idêntico ao modelo consolidado. */
public final class DeliveryPdf {
 private DeliveryPdf(){}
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
   String todayStr=shortDate(System.currentTimeMillis());
   try(Layout layout=new Layout(doc,normal,bold,todayStr)){
    layout.drawCentered("ROTA EM MÃOS", layout.y + 14, 17, true, Color.BLACK);
    layout.y += 20;
    layout.drawCentered("RELATÓRIO CONSOLIDADO DE ENTREGAS   " + todayStr, layout.y + 8, 8.5f, true, 0xff555555);
    layout.y += 18;
    layout.draw(title.toUpperCase(new Locale("pt","BR")), 51, layout.y + 11, 13, true, 0xff17365d);
    layout.y += 15;
    layout.draw(todayStr + "   Saída " + time(System.currentTimeMillis()), 51, layout.y + 8, 8.5f, false, 0xff555555);
    layout.y += 16;
    if(stops.isEmpty()){
     layout.draw("Nenhum cliente neste relatório.", 51, layout.y + 10, 10, false, Color.BLACK);
     layout.y += 16;
    }
    for(int i=0;i<stops.size();i++){
     JSONObject s=stops.get(i);
     String clientName=(i+1)+". "+s.optString("name","Cliente");
     String entrega=s.optLong("delivered")>0?"concluída às "+time(s.optLong("delivered")):"pendente";
     String method=s.optString("payment_method");
     String pagamento=s.optLong("paid_at")>0?"pago":"pendente";
     String paymentLine="Entrega: "+entrega+"    Pagamento: "+pagamento+" | Forma: "+(method.isEmpty()?"não informada":method);
     layout.clientCard(clientName, paymentLine, empty(s.optString("note")), empty(s.optString("delivery_note")));
    }
    layout.ensure(24);layout.y += 6;
    layout.draw("Informações registradas manualmente. Este relatório não é comprovante bancário nem nota fiscal.", 51, layout.y + 8, 8, false, 0xff777777);
   }
   doc.save(file);
  }
 }
 private static String empty(String s){return s==null||s.isBlank()?"Sem observações.":s.trim();}
 private static String shortDate(long time){return new SimpleDateFormat("dd/MM/yyyy",new Locale("pt","BR")).format(new Date(time));}
 private static String time(long time){return new SimpleDateFormat("HH:mm",new Locale("pt","BR")).format(new Date(time));}

 private static final class Layout implements Closeable {
  static final float CARD_X=51f, CARD_W=493.2f, TEXT_X=58f, MAX_TEXT_W=477f;
  final PDDocument doc;final PDFont normal,bold;PDPageContentStream stream;float y;int number;final String footerDate;
  Layout(PDDocument d,PDFont n,PDFont b,String date) throws IOException{doc=d;normal=n;bold=b;footerDate=date;newPage();}
  void newPage() throws IOException{
   if(stream!=null)stream.close();PDPage page=new PDPage(PDRectangle.A4);doc.addPage(page);number++;
   stream=new PDPageContentStream(doc,page);
   // Rodapé idêntico ao modelo
   draw("Rota em Mãos   "+footerDate, CARD_X, 820, 8, false, 0xff666666);
   draw("Página "+number, 512, 820, 8, false, 0xff666666);
   y=46;
  }
  void draw(String s,float x,float top,float size,boolean strong,int color) throws IOException {
   String safe=supported(s,strong?bold:normal);
   stream.beginText();stream.setFont(strong?bold:normal,size);
   stream.setNonStrokingColor((color>>16)&255,(color>>8)&255,color&255);
   stream.newLineAtOffset(x,PDRectangle.A4.getHeight()-top);
   stream.showText(safe);stream.endText();
  }
  void drawCentered(String s,float top,float size,boolean strong,int color) throws IOException {
   PDFont font=strong?bold:normal;String safe=supported(s,font);
   float w=font.getStringWidth(safe)/1000f*size;
   float x=(PDRectangle.A4.getWidth()-w)/2f;
   draw(safe,x,top,size,strong,color);
  }
  void ensure(float h) throws IOException{if(y+h>800)newPage();}

  void clientCard(String clientTitle,String paymentInfo,String clientNote,String deliveryNote) throws IOException {
   float size=8.2f, lineHeight=11.5f;
   List<String> noteLines=wrapText("Observação do cliente: ",clientNote,size,MAX_TEXT_W);
   List<String> deliveryLines=wrapText("Observação desta entrega: ",deliveryNote,size,MAX_TEXT_W);
   float hPayment=lineHeight;
   float hNote=Math.max(1,noteLines.size())*lineHeight;
   float hDelivery=Math.max(1,deliveryLines.size())*lineHeight;
   float totalCardHeight=20f+6f+hPayment+4f+hNote+4f+hDelivery+6f;

   ensure(totalCardHeight+5f);

   // Fundo do cabeçalho do card (#f0f3f7)
   stream.setNonStrokingColor(240,243,247);
   stream.addRect(CARD_X,PDRectangle.A4.getHeight()-y-20f,CARD_W,20f);
   stream.fill();

   // Borda externa do card (#c9d1da)
   stream.setStrokingColor(201,209,218);
   stream.setLineWidth(0.45f);
   stream.addRect(CARD_X,PDRectangle.A4.getHeight()-y-totalCardHeight,CARD_W,totalCardHeight);
   stream.stroke();

   // Linha separadora do cabeçalho
   stream.setLineWidth(0.5f);
   stream.moveTo(CARD_X,PDRectangle.A4.getHeight()-y-20f);
   stream.lineTo(CARD_X+CARD_W,PDRectangle.A4.getHeight()-y-20f);
   stream.stroke();

   // Nome do cliente no cabeçalho do card
   draw(clientTitle,TEXT_X,y+14f,10f,true,0x111111);

   // Linha de entrega e pagamento
   float curTop=y+20f+6f;
   drawLabeledLine("Entrega: ","Pagamento: ",paymentInfo,curTop+size,size);
   curTop+=hPayment+4f;

   // Observação do cliente
   drawBlock("Observação do cliente: ",noteLines,curTop,size,lineHeight);
   curTop+=hNote+4f;

   // Observação desta entrega
   drawBlock("Observação desta entrega: ",deliveryLines,curTop,size,lineHeight);

   y+=totalCardHeight+5f;
  }

  void drawLabeledLine(String label1,String label2,String text,float topY,float size) throws IOException {
   // Formato esperado: "Entrega: <entrega>    Pagamento: <pagamento> | Forma: <forma>"
   int idxPay=text.indexOf(label2);
   if(idxPay>0){
    String part1=text.substring(label1.length(),idxPay).trim();
    String part2=text.substring(idxPay+label2.length()).trim();
    float x=TEXT_X;
    draw(label1,x,topY,size,true,Color.BLACK);
    x+=bold.getStringWidth(supported(label1,bold))/1000f*size;
    draw(part1+"    ",x,topY,size,false,Color.BLACK);
    x+=normal.getStringWidth(supported(part1+"    ",normal))/1000f*size;
    draw(label2,x,topY,size,true,Color.BLACK);
    x+=bold.getStringWidth(supported(label2,bold))/1000f*size;
    draw(part2,x,topY,size,false,Color.BLACK);
   }else{
    draw(text,TEXT_X,topY,size,false,Color.BLACK);
   }
  }

  void drawBlock(String label,List<String> lines,float startTop,float size,float lineHeight) throws IOException {
   for(int i=0;i<lines.size();i++){
    float lineTop=startTop+size+(i*lineHeight);
    if(i==0){
     draw(label,TEXT_X,lineTop,size,true,Color.BLACK);
     float labelW=bold.getStringWidth(supported(label,bold))/1000f*size;
     draw(lines.get(0),TEXT_X+labelW,lineTop,size,false,Color.BLACK);
    }else{
     draw(lines.get(i),TEXT_X,lineTop,size,false,Color.BLACK);
    }
   }
  }

  List<String> wrapText(String label,String value,float size,float maxW) throws IOException {
   List<String> out=new ArrayList<>();
   float labelW=bold.getStringWidth(supported(label,bold))/1000f*size;
   float firstLineMax=maxW-labelW;
   String[] paragraphs=value.replace("\r","").split("\n",-1);
   boolean first=true;
   for(String p:paragraphs){
    String rest=supported(p,normal).trim();
    if(rest.isEmpty()){if(first){out.add("");first=false;}continue;}
    while(!rest.isEmpty()){
     float allowed=first?firstLineMax:maxW;
     int count=0;float width=0;
     while(count<rest.length()){
      int end=count+Character.charCount(rest.codePointAt(count));
      float next=normal.getStringWidth(rest.substring(count,end))/1000f*size;
      if(width+next>allowed&&count>0)break;
      width+=next;count=end;
     }
     if(count<rest.length()){int space=rest.lastIndexOf(' ',count);if(space>0)count=space;}
     out.add(rest.substring(0,count).stripLeading());
     rest=rest.substring(count).stripLeading();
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
