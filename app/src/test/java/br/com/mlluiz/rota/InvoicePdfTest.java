package br.com.mlluiz.rota;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import java.io.File;
import java.util.*;
import static org.junit.Assert.*;

/** Comprovante de conferência: valores faturados, entregues e assinatura. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=28)
public class InvoicePdfTest {
    private File sample(String name){File dir=new File("build/reports/pdf-samples");dir.mkdirs();return new File(dir,name);}

    @Test public void proofShowsInvoicedDeliveredAndDifference() throws Exception {
        List<InvoiceParser.Item> items=InvoiceParser.parse("Pão francês;10;12,50\nRosca;2;20,00");
        File pdf=sample("conferencia-nota.pdf");
        InvoicePdf.write(RuntimeEnvironment.getApplication(),pdf,"Medalhão","1234",items,List.of(8,2),null,1794405600000L);
        assertTrue(pdf.length()>1000);
        try(com.tom_roush.pdfbox.pdmodel.PDDocument doc=com.tom_roush.pdfbox.pdmodel.PDDocument.load(pdf)){
            String text=new com.tom_roush.pdfbox.text.PDFTextStripper().getText(doc);
            assertTrue(text.contains("Conferência de nota fiscal"));
            assertTrue(text.contains("Medalhão"));
            assertTrue(text.contains("1234"));
            assertTrue(text.contains("Pão francês"));
            assertTrue(text.contains("Faturado:"));
            assertTrue(text.contains("Entregue:"));
            assertTrue(text.contains("Diferença:"));
            assertTrue("mostra o que faltou",text.contains("R$ 20,00"));
            assertTrue(text.contains("Assinatura do cliente"));
        }
    }

    @Test public void proofWithoutSignatureStillGenerates() throws Exception {
        List<InvoiceParser.Item> items=InvoiceParser.parse("Bolo;1;35,00");
        File pdf=sample("conferencia-sem-assinatura.pdf");
        InvoicePdf.write(RuntimeEnvironment.getApplication(),pdf,"Boa Sorte","",items,List.of(1),null,0);
        assertTrue(pdf.length()>800);
        try(com.tom_roush.pdfbox.pdmodel.PDDocument doc=com.tom_roush.pdfbox.pdmodel.PDDocument.load(pdf)){
            String text=new com.tom_roush.pdfbox.text.PDFTextStripper().getText(doc);
            assertTrue(text.contains("Boa Sorte"));
            assertTrue(text.contains("não informada"));
        }
    }
}
