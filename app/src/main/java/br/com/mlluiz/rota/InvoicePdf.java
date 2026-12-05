package br.com.mlluiz.rota;

import android.content.Context;
import android.graphics.Color;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.pdmodel.*;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import com.tom_roush.pdfbox.pdmodel.font.*;
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;

/**
 * Comprovante de conferência da nota fiscal: itens faturados, o que foi realmente
 * entregue, o valor a pagar e a assinatura do cliente.
 */
public final class InvoicePdf {
    private InvoicePdf(){}
    private static final float MARGIN=42.52f, WIDTH=510.24f;

    /**
     * @param items      itens faturados
     * @param delivered  quantidade entregue de cada item, na mesma ordem
     * @param signature  caminho do PNG da assinatura, ou null
     */
    public static File create(Context context,String clientName,String number,List<InvoiceParser.Item> items,List<Integer> delivered,String signaturePath,long signedAt) throws IOException {
        return create(context,clientName,number,items,delivered,signaturePath,signedAt,null);
    }
    static File create(Context context,String clientName,String number,List<InvoiceParser.Item> items,List<Integer> delivered,String signaturePath,long signedAt,org.json.JSONObject visit) throws IOException {
        File dir=new File(context.getCacheDir(),"reports");
        if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Não foi possível criar o comprovante");
        File out=File.createTempFile("conferencia-",".pdf",dir);
        try{
            write(context,out,clientName,number,items,delivered,signaturePath,signedAt,visit);
            return out;
        }catch(IOException|RuntimeException e){
            out.delete();
            throw e;
        }
    }

    public static void write(Context context,File file,String clientName,String number,List<InvoiceParser.Item> items,List<Integer> delivered,String signaturePath,long signedAt) throws IOException {
        write(context,file,clientName,number,items,delivered,signaturePath,signedAt,null);
    }
    private static void write(Context context,File file,String clientName,String number,List<InvoiceParser.Item> items,List<Integer> delivered,String signaturePath,long signedAt,org.json.JSONObject visit) throws IOException {
        PDFBoxResourceLoader.init(context.getApplicationContext());
        try(PDDocument doc=new PDDocument()){
            PDType0Font normal,bold;
            try(InputStream in=context.getAssets().open("fonts/DejaVuSans.ttf")){normal=PDType0Font.load(doc,in,true);}
            try(InputStream in=context.getAssets().open("fonts/DejaVuSans-Bold.ttf")){bold=PDType0Font.load(doc,in,true);}
            PDPage page=new PDPage(PDRectangle.A4);
            doc.addPage(page);
            try(PDPageContentStream stream=new PDPageContentStream(doc,page)){
                Painter paint=new Painter(stream,normal,bold);
                String when=stamp(signedAt>0?signedAt:System.currentTimeMillis());
                paint.text("SAINTDENI ROTAS",MARGIN,60,16,true,Color.BLACK);
                paint.text("Conferência de nota fiscal",MARGIN,78,9,false,0xff7f7f7f);
                paint.text("Cliente: "+clientName,MARGIN,104,11,true,Color.BLACK);
                paint.text("Nota: "+(number==null||number.isBlank()?"não informada":number)+"    Conferida em "+when,MARGIN,120,9,false,0xff333333);
                paint.line(MARGIN,130,MARGIN+WIDTH,130);
                paint.text("ITEM",MARGIN,146,8.5f,true,0xff333333);
                paint.text("FATURADO",MARGIN+240,146,8.5f,true,0xff333333);
                paint.text("ENTREGUE",MARGIN+340,146,8.5f,true,0xff333333);
                paint.text("VALOR",MARGIN+430,146,8.5f,true,0xff333333);
                paint.line(MARGIN,152,MARGIN+WIDTH,152);
                float y=168;
                long invoiced=0,payable=0;
                for(int i=0;i<items.size();i++){
                    InvoiceParser.Item item=items.get(i);
                    int qty=i<delivered.size()?Math.max(0,delivered.get(i)):item.qty();
                    long itemPayable=(long)qty*item.unitCents();
                    invoiced+=item.total();
                    payable+=itemPayable;
                    String description=item.description().length()>38?item.description().substring(0,38):item.description();
                    paint.text(description,MARGIN,y,9,false,Color.BLACK);
                    paint.text(item.qty()+" x "+InvoiceParser.money(item.unitCents()),MARGIN+240,y,9,false,Color.BLACK);
                    paint.text(String.valueOf(qty),MARGIN+340,y,9,false,qty==item.qty()?Color.BLACK:0xffb35900);
                    paint.text(InvoiceParser.money(itemPayable),MARGIN+430,y,9,false,Color.BLACK);
                    y+=14;
                    if(y>720){break;}
                }
                paint.line(MARGIN,y+4,MARGIN+WIDTH,y+4);
                y+=22;
                paint.text("Faturado: "+InvoiceParser.money(invoiced),MARGIN,y,10,true,Color.BLACK);
                paint.text("Entregue: "+InvoiceParser.money(payable),MARGIN,y+16,10,true,Color.BLACK);
                long difference=invoiced-payable;
                paint.text("Diferença: "+InvoiceParser.money(Math.abs(difference))+(difference>0?" a menos":difference<0?" a mais":""),MARGIN,y+32,10,false,difference==0?Color.BLACK:0xffb35900);
                float signatureTop=y+58;
                paint.text("Assinatura do cliente",MARGIN,signatureTop,9,true,0xff333333);
                if(signaturePath!=null&&!signaturePath.isBlank()){
                    try{
                        PDImageXObject image=PDImageXObject.createFromFile(signaturePath,doc);
                        float maxWidth=220, maxHeight=80;
                        float scale=Math.min(maxWidth/image.getWidth(),maxHeight/image.getHeight());
                        stream.drawImage(image,MARGIN,signatureTop-90,image.getWidth()*scale,image.getHeight()*scale);
                    }catch(Exception ignored){}
                }
                paint.text(when+"    Assinatura registrada no aplicativo, sem valor fiscal.",MARGIN,signatureTop+118,8,false,0xff7f7f7f);
            }
            if(visit!=null)DeliveryPdf.appendVisit(doc,normal,bold,visit);
            doc.save(file);
        }
    }

    private static String stamp(long time){return new SimpleDateFormat("dd/MM/yyyy HH:mm",new Locale("pt","BR")).format(new Date(time));}

    private static final class Painter {
        final PDPageContentStream stream;final PDFont normal,bold;
        Painter(PDPageContentStream s,PDFont n,PDFont b){stream=s;normal=n;bold=b;}
        void text(String value,float x,float top,float size,boolean strong,int color) throws IOException {
            PDFont font=strong?bold:normal;
            stream.beginText();
            stream.setFont(font,size);
            stream.setNonStrokingColor((color>>16)&255,(color>>8)&255,color&255);
            stream.newLineAtOffset(x,PDRectangle.A4.getHeight()-top);
            stream.showText(supported(value,font));
            stream.endText();
        }
        void line(float x1,float y1,float x2,float y2) throws IOException {
            stream.setStrokingColor(187,187,187);
            stream.setLineWidth(0.6f);
            stream.moveTo(x1,PDRectangle.A4.getHeight()-y1);
            stream.lineTo(x2,PDRectangle.A4.getHeight()-y2);
            stream.stroke();
        }
        String supported(String value,PDFont font) throws IOException{
            StringBuilder out=new StringBuilder();
            for(int i=0;i<value.length();){
                int cp=value.codePointAt(i);i+=Character.charCount(cp);
                String c=new String(Character.toChars(cp));
                try{font.encode(c);out.append(c);}catch(IllegalArgumentException e){out.append('?');}
            }
            return out.toString();
        }
    }
}
