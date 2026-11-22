package br.com.mlluiz.rota;

import android.content.Context;
import android.graphics.*;
import android.view.MotionEvent;
import android.view.View;
import java.io.File;
import java.io.FileOutputStream;

/** Área para o cliente assinar com o dedo; salva a assinatura em PNG. */
final class SignatureView extends View {
    private final Path path=new Path();
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private float lastX,lastY;
    private boolean empty=true;

    SignatureView(Context context){
        super(context);
        setBackgroundColor(Color.WHITE);
        paint.setColor(Color.BLACK);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(4f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
    }

    boolean isEmpty(){return empty;}
    void clear(){path.reset();empty=true;invalidate();}

    @Override protected void onDraw(Canvas canvas){
        super.onDraw(canvas);
        canvas.drawPath(path,paint);
        if(empty){
            Paint hint=new Paint(Paint.ANTI_ALIAS_FLAG);
            hint.setColor(0xff9aa5a1);
            hint.setTextSize(getResources().getDisplayMetrics().density*14);
            canvas.drawText("Assine aqui com o dedo",16*density(),getHeight()/2f,hint);
        }
    }
    private float density(){return getResources().getDisplayMetrics().density;}

    @Override public boolean onTouchEvent(MotionEvent event){
        switch(event.getActionMasked()){
            case MotionEvent.ACTION_DOWN -> {path.moveTo(event.getX(),event.getY());lastX=event.getX();lastY=event.getY();empty=false;}
            case MotionEvent.ACTION_MOVE -> {path.quadTo(lastX,lastY,(lastX+event.getX())/2,(lastY+event.getY())/2);lastX=event.getX();lastY=event.getY();}
            case MotionEvent.ACTION_UP -> {path.lineTo(event.getX(),event.getY());invalidate();}
            default -> {return false;}
        }
        invalidate();
        return true;
    }

    /** Grava a assinatura num PNG no cache e devolve o caminho, ou null quando está vazia. */
    String savePng(File directory,String name){
        if(empty||getWidth()==0||getHeight()==0)return null;
        Bitmap bitmap=Bitmap.createBitmap(getWidth(),getHeight(),Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(bitmap);
        canvas.drawColor(Color.WHITE);
        draw(canvas);
        File file=new File(directory,name);
        try(FileOutputStream out=new FileOutputStream(file)){
            bitmap.compress(Bitmap.CompressFormat.PNG,100,out);
            return file.getAbsolutePath();
        }catch(Exception e){
            return null;
        }finally{
            bitmap.recycle();
        }
    }
}
