package br.com.mlluiz.rota;
import android.net.Uri;
import androidx.core.content.FileProvider;
/** This provider exposes only PDF reports under cache/reports. */
public final class ReportFileProvider extends FileProvider {
 @Override public String getType(Uri uri){return "application/pdf";}
}
