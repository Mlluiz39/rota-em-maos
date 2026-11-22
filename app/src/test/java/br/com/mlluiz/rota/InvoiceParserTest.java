package br.com.mlluiz.rota;

import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

/** Leitura da nota colada e as contas da conferência. */
public class InvoiceParserTest {
    @Test public void readsSemicolonLines(){
        List<InvoiceParser.Item> items=InvoiceParser.parse("Pão francês;10;12,50\nRosca;4;3,00");
        assertEquals(2,items.size());
        assertEquals("Pão francês",items.get(0).description());
        assertEquals(10,items.get(0).qty());
        assertEquals(1250,items.get(0).unitCents());
        assertEquals(12500,items.get(0).total());
    }
    @Test public void readsSpacedLines(){
        InvoiceParser.Item priced=InvoiceParser.parseLine("Pão de queijo 3 8,90");
        assertNotNull(priced);
        assertEquals(3,priced.qty());
        assertEquals(890,priced.unitCents());
        InvoiceParser.Item crossed=InvoiceParser.parseLine("10 x 12,50 Pão francês");
        assertNotNull(crossed);
        assertEquals("Pão francês",crossed.description());
        assertEquals(10,crossed.qty());
    }
    @Test public void moneyHandlesThousandsCommaAndDot(){
        assertEquals(Long.valueOf(123456),InvoiceParser.money("1.234,56"));
        assertEquals(Long.valueOf(1250),InvoiceParser.money("R$ 12,50"));
        assertEquals(Long.valueOf(1250),InvoiceParser.money("12.50"));
        assertNull(InvoiceParser.money("abc"));
        assertNull(InvoiceParser.money("-5"));
    }
    @Test public void ignoresBlankAndUnreadableLines(){
        assertEquals(1,InvoiceParser.parse("\n\nPão;2;5,00\ntotal 100,00\n\n").size());
        assertTrue(InvoiceParser.parse(null).isEmpty());
        assertTrue(InvoiceParser.parse("").isEmpty());
    }
    @Test public void totalsAndPayableWithShortDelivery(){
        List<InvoiceParser.Item> items=InvoiceParser.parse("Pão;10;12,50\nRosca;2;20,00");
        assertEquals(16500,InvoiceParser.total(items));
        assertEquals(16500,InvoiceParser.payable(items,Arrays.asList(10,2)));
        assertEquals(12000,InvoiceParser.payable(items,Arrays.asList(8,1)));
        assertEquals(0,InvoiceParser.payable(items,Arrays.asList(0,0)));
        assertEquals("R$ 125,00",InvoiceParser.money(12500));
    }
    @Test public void payableIgnoresMissingDeliveredEntries(){
        List<InvoiceParser.Item> items=InvoiceParser.parse("Pão;10;10,00");
        assertEquals(10000,InvoiceParser.payable(items,new ArrayList<>()));
    }
}
