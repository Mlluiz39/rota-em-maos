package br.com.mlluiz.rota;

import android.content.Context;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import java.io.File;
import java.util.*;
import static org.junit.Assert.*;

/** Conferência da nota: guardar itens, ajustar entregue, assinar e gerar o comprovante. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=28)
public class InvoiceStoreTest {
    private Context context;private Store db;
    @Before public void before(){
        context=RuntimeEnvironment.getApplication();
        context.deleteDatabase("routes.db");
        db=new Store(context);
    }
    @After public void after(){
        try{db.close();}catch(Exception ignored){}
        context.deleteDatabase("routes.db");
    }
    private long client(String name){return db.insert("clients",Store.values("name",name,"note","Confeitaria","lat",-23.6,"lon",-46.4,"address",""));}

    @Test public void savesAdjustsAndSignsInvoice(){
        long c=client("Medalhão"),t=db.createTrip("Confeitaria");
        List<InvoiceParser.Item> items=InvoiceParser.parse("Pão francês;10;12,50\nRosca;2;20,00");
        long invoice=db.saveInvoice(t,c,"1234",items);
        List<JSONObject> rows=db.invoiceItems(invoice);
        assertEquals(2,rows.size());
        assertEquals("Pão francês",rows.get(0).optString("description"));
        assertEquals(10,rows.get(0).optInt("delivered"));
        assertEquals(16500,InvoiceParser.total(items));
        db.setInvoiceItemDelivered(rows.get(0).optLong("id"),8);
        List<Integer> delivered=new ArrayList<>();
        for(JSONObject r:db.invoiceItems(invoice))delivered.add(r.optInt("delivered"));
        assertEquals(14000,InvoiceParser.payable(items,delivered));
        db.setInvoiceSignature(invoice,"/tmp/assinatura.png",1794405600000L);
        JSONObject saved=db.invoice(t,c);
        assertEquals("1234",saved.optString("number"));
        assertEquals("/tmp/assinatura.png",saved.optString("signature"));
        assertEquals(1794405600000L,saved.optLong("signed_at"));
    }

    @Test public void reloadingTheSameClientReplacesItems(){
        long c=client("Boa Sorte"),t=db.createTrip("Confeitaria");
        long first=db.saveInvoice(t,c,"1",InvoiceParser.parse("Pão;5;10,00"));
        long second=db.saveInvoice(t,c,"2",InvoiceParser.parse("Pão;5;10,00\nBolo;1;35,00"));
        assertEquals(first,second);
        assertEquals(2,db.invoiceItems(second).size());
        assertEquals("2",db.invoice(t,c).optString("number"));
        db.deleteInvoice(t,c);
        assertNull(db.invoice(t,c));
        assertTrue(db.invoiceItems(second).isEmpty());
    }

    @Test public void invoiceSurvivesBackupAndRestore() throws Exception {
        long c=client("Dona Lurdes"),t=db.createTrip("Confeitaria");
        long invoice=db.saveInvoice(t,c,"77",InvoiceParser.parse("Pão;10;12,50"));
        db.setInvoiceItemDelivered(db.invoiceItems(invoice).get(0).optLong("id"),6);
        String backup=db.backup();
        db.deleteInvoice(t,c);
        assertNull(db.invoice(t,c));
        db.restore(backup);
        JSONObject restored=db.invoice(t,c);
        assertNotNull("nota restaurada",restored);
        assertEquals("77",restored.optString("number"));
        assertEquals(6,db.invoiceItems(restored.optLong("id")).get(0).optInt("delivered"));
    }

    @Test public void productsFromEveryInvoiceEnterTheCatalogOnce(){
        long c=client("Medalhão"),t=db.createTrip("Confeitaria");
        db.saveInvoice(t,c,"1",InvoiceParser.parse("Pão francês;10;12,50\nRosca;2;20,00"));
        db.saveInvoice(t,c,"2",InvoiceParser.parse("PÃO FRANCÊS;5;12,50\nBolo;1;35,00"));
        List<String> names=new ArrayList<>();
        for(JSONObject product:db.productCatalog())names.add(product.optString("name"));
        assertEquals("três produtos, sem repetir maiúscula",3,names.size());
        assertEquals("Bolo",names.get(0));
        assertEquals("Pão francês",names.get(1));
        assertEquals("Rosca",names.get(2));
    }

    @Test public void conferenceSummaryCountsMissingItemsAndValue(){
        long c=client("Boa Sorte"),t=db.createTrip("Confeitaria");
        long invoice=db.saveInvoice(t,c,"9",InvoiceParser.parse("Pão francês;10;12,50\nRosca;2;20,00"));
        assertEquals("sem conferência ainda", "", db.invoiceSummary(t,c));
        List<JSONObject> rows=db.invoiceItems(invoice);
        db.setInvoiceItemDelivered(rows.get(0).optLong("id"),8);
        db.setInvoiceConference(invoice,1794405600000L);
        String summary=db.invoiceSummary(t,c);
        assertTrue(summary,summary.contains("2 itens a menos"));
        assertTrue(summary,summary.contains("R$ 25,00"));
        db.setInvoiceItemDelivered(rows.get(0).optLong("id"),10);
        assertEquals("Conferência: tudo entregue",db.invoiceSummary(t,c));
    }

    @Test public void productsSurviveBackupAndRestore() throws Exception {
        long c=client("Dona Lurdes"),t=db.createTrip("Confeitaria");
        db.saveInvoice(t,c,"5",InvoiceParser.parse("Broa de milho;3;8,00"));
        String backup=db.backup();
        db.exec("DELETE FROM products");
        assertEquals(0,db.productCatalog().size());
        db.restore(backup);
        assertEquals(1,db.productCatalog().size());
        assertEquals("Broa de milho",db.productCatalog().get(0).optString("name"));
    }
}
