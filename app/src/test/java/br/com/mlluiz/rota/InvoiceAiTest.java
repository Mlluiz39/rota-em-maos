package br.com.mlluiz.rota;

import org.json.JSONObject;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

/** Leitura da resposta do Gemini e conversão para as linhas da conferência. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=28)
public class InvoiceAiTest {

    private String response(String itemsJson) throws Exception{
        return "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":"+JSONObject.quote(itemsJson)+"}]}}]}";
    }

    @Test public void readsItemsFromStructuredAnswer() throws Exception{
        String body=response("{\"items\":[{\"description\":\"Pão francês\",\"qty\":10,\"unit_price\":12.5},"
            +"{\"description\":\"Rosca doce\",\"qty\":2,\"unit_price\":20}]}");
        List<InvoiceParser.Item> items=InvoiceAi.parseResponse(body);
        assertEquals(2,items.size());
        assertEquals("Pão francês",items.get(0).description());
        assertEquals(10,items.get(0).qty());
        assertEquals(1250,items.get(0).unitCents());
        assertEquals(2000,items.get(1).unitCents());
    }

    @Test public void readsAnswerWrappedInCodeFence() throws Exception{
        String body=response("```json\n{\"items\":[{\"description\":\"Bolo\",\"qty\":1,\"unit_price\":35.9}]}\n```");
        List<InvoiceParser.Item> items=InvoiceAi.parseResponse(body);
        assertEquals(1,items.size());
        assertEquals(3590,items.get(0).unitCents());
    }

    @Test public void skipsUnreadableRows() throws Exception{
        String body=response("{\"items\":[{\"description\":\"\",\"qty\":2,\"unit_price\":5},"
            +"{\"description\":\"Sem preço\",\"qty\":2},"
            +"{\"description\":\"Sem quantidade\",\"qty\":0,\"unit_price\":5},"
            +"{\"description\":\"Pão\",\"qty\":3,\"unit_price\":4}]}");
        List<InvoiceParser.Item> items=InvoiceAi.parseResponse(body);
        assertEquals(1,items.size());
        assertEquals("Pão",items.get(0).description());
    }

    @Test public void emptyImageGivesEmptyList() throws Exception{
        assertEquals(0,InvoiceAi.parseResponse(response("{\"items\":[]}")).size());
        assertEquals(0,InvoiceAi.parseResponse(response("{}")).size());
    }

    @Test public void apiErrorBecomesReadableMessage() throws Exception{
        try{
            InvoiceAi.parseResponse("{\"error\":{\"message\":\"API key not valid\"}}");
            fail("deveria falhar");
        }catch(org.json.JSONException expected){
            assertTrue(expected.getMessage().contains("API key not valid"));
        }
        try{
            InvoiceAi.parseResponse("{\"candidates\":[]}");
            fail("deveria falhar");
        }catch(org.json.JSONException expected){}
    }

    @Test public void textIsReadyToPasteIntoTheConferenceField() throws Exception{
        List<InvoiceParser.Item> items=List.of(new InvoiceParser.Item("Pão francês",10,1250),new InvoiceParser.Item("Rosca",2,2000));
        assertEquals("Pão francês;10;12,50\nRosca;2;20,00",InvoiceAi.asText(items));
        List<InvoiceParser.Item> roundTrip=InvoiceParser.parse(InvoiceAi.asText(items));
        assertEquals(2,roundTrip.size());
        assertEquals(1250,roundTrip.get(0).unitCents());
    }

    @Test public void requestForcesJsonAndCarriesTheImage() throws Exception{
        JSONObject body=new JSONObject(InvoiceAi.requestBody(null,"QUJD"));
        assertEquals("application/json",body.getJSONObject("generationConfig").getString("responseMimeType"));
        JSONObject inline=body.getJSONArray("contents").getJSONObject(0).getJSONArray("parts").getJSONObject(1).getJSONObject("inline_data");
        assertEquals("image/jpeg",inline.getString("mime_type"));
        assertEquals("QUJD",inline.getString("data"));
        assertTrue("pede os campos da conferência",body.toString().contains("unit_price"));
        assertTrue("exige JSON na resposta",body.getJSONObject("generationConfig").has("responseSchema"));
    }
}
