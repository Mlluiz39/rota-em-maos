package br.com.mlluiz.rota;

import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Lê a foto da nota com a API do Gemini e devolve os itens em texto para a conferência.
 * A IA apenas pré-preenche: o texto vai para o campo que você revisa antes de carregar,
 * então um item errado é corrigido por você, não aceito em silêncio.
 */
public final class InvoiceAi {
    private InvoiceAi(){}
    public static final String DEFAULT_MODEL="gemini-2.5-flash";
    private static final int MAX_RESPONSE=256*1024;

    static final String PROMPT="Você lê notas fiscais de uma panificadora. Transcreva a tabela de produtos "
        +"da imagem, linha por linha, sem inventar, sem somar e sem incluir cabeçalho, totais, impostos ou rodapé. "
        +"Para cada produto devolva description (texto como está impresso), qty (quantidade inteira faturada) e "
        +"unit_price (valor unitário em reais, número com ponto decimal). Se a imagem estiver ilegível, devolva lista vazia.";

    /** Corpo da requisição para generateContent, com JSON forçado na resposta. */
    public static String requestBody(byte[] jpegBase64OrNull,String base64) throws JSONException {
        JSONObject inline=new JSONObject().put("mime_type","image/jpeg").put("data",base64);
        JSONArray parts=new JSONArray()
            .put(new JSONObject().put("text",PROMPT))
            .put(new JSONObject().put("inline_data",inline));
        JSONObject content=new JSONObject().put("parts",parts);
        JSONObject schema=new JSONObject()
            .put("type","object")
            .put("properties",new JSONObject().put("items",new JSONObject()
                .put("type","array")
                .put("items",new JSONObject()
                    .put("type","object")
                    .put("properties",new JSONObject()
                        .put("description",new JSONObject().put("type","string"))
                        .put("qty",new JSONObject().put("type","integer"))
                        .put("unit_price",new JSONObject().put("type","number")))
                    .put("required",new JSONArray().put("description").put("qty").put("unit_price")))));
        JSONObject generation=new JSONObject().put("temperature",0).put("responseMimeType","application/json").put("responseSchema",schema);
        return new JSONObject()
            .put("contents",new JSONArray().put(content))
            .put("generationConfig",generation)
            .toString();
    }

    /** Extrai os itens do JSON devolvido pelo Gemini. Aceita resposta em bloco de código. */
    public static List<InvoiceParser.Item> parseResponse(String body) throws JSONException {
        JSONObject root=new JSONObject(body);
        if(root.has("error")){
            JSONObject error=root.optJSONObject("error");
            String message=error==null?"falha na API":error.optString("message","falha na API");
            throw new JSONException("Gemini: "+message);
        }
        JSONArray candidates=root.optJSONArray("candidates");
        if(candidates==null||candidates.length()==0)throw new JSONException("Gemini não devolveu resposta");
        JSONObject candidate=candidates.getJSONObject(0);
        JSONObject content=candidate.optJSONObject("content");
        JSONArray parts=content==null?null:content.optJSONArray("parts");
        if(parts==null||parts.length()==0)throw new JSONException("Gemini não devolveu conteúdo");
        StringBuilder text=new StringBuilder();
        for(int i=0;i<parts.length();i++)text.append(parts.getJSONObject(i).optString("text",""));
        String json=text.toString().trim();
        int start=json.indexOf('{'),end=json.lastIndexOf('}');
        if(start<0||end<=start)throw new JSONException("Resposta sem JSON de itens");
        JSONObject parsed=new JSONObject(json.substring(start,end+1));
        JSONArray items=parsed.optJSONArray("items");
        List<InvoiceParser.Item> out=new ArrayList<>();
        if(items==null)return out;
        for(int i=0;i<items.length();i++){
            JSONObject row=items.optJSONObject(i);
            if(row==null)continue;
            String description=row.optString("description","").trim();
            int qty=row.optInt("qty",0);
            long cents;
            if(row.has("unit_price"))cents=Math.round(row.optDouble("unit_price",0)*100);
            else if(row.has("unit_cents"))cents=row.optLong("unit_cents",0);
            else continue;
            if(description.isEmpty()||qty<=0||cents<=0)continue;
            out.add(new InvoiceParser.Item(description,qty,cents));
        }
        return out;
    }

    /** Formata para o campo de conferência: uma linha "Produto;quantidade;preço" por item. */
    public static String asText(List<InvoiceParser.Item> items){
        StringBuilder out=new StringBuilder();
        for(InvoiceParser.Item item:items){
            if(out.length()>0)out.append('\n');
            out.append(item.description()).append(';').append(item.qty()).append(';')
                .append(String.format(new Locale("pt","BR"),"%.2f",item.unitCents()/100.0));
        }
        return out.toString();
    }

    /** Envia a foto ao Gemini e devolve os itens lidos. Bloqueante: chamar fora da thread principal. */
    public static List<InvoiceParser.Item> recognize(String apiKey,String model,byte[] jpeg) throws Exception {
        if(apiKey==null||apiKey.isBlank())throw new IOException("Informe a chave da API Gemini em Configurações.");
        if(jpeg==null||jpeg.length==0)throw new IOException("Foto vazia. Tire outra.");
        String chosen=model==null||model.isBlank()?DEFAULT_MODEL:model.trim();
        String base64=Base64.getEncoder().encodeToString(jpeg);
        String body=requestBody(null,base64);
        URL url=new URL("https://generativelanguage.googleapis.com/v1beta/models/"+chosen+":generateContent?key="+URLEncoder.encode(apiKey.trim(),"UTF-8"));
        HttpURLConnection connection=(HttpURLConnection)url.openConnection();
        try{
            connection.setConnectTimeout(20000);
            connection.setReadTimeout(60000);
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type","application/json; charset=utf-8");
            try(OutputStream out=connection.getOutputStream()){
                out.write(body.getBytes(StandardCharsets.UTF_8));
            }
            int code=connection.getResponseCode();
            InputStream stream=code>=200&&code<300?connection.getInputStream():connection.getErrorStream();
            String response="";
            if(stream!=null)response=new String(Router.readLimited(stream,MAX_RESPONSE),StandardCharsets.UTF_8);
            if(code<200||code>=300){
                String detail=response;
                try{
                    JSONObject error=new JSONObject(response).optJSONObject("error");
                    if(error!=null)detail=error.optString("message",response);
                }catch(JSONException ignored){}
                throw new IOException("Gemini respondeu "+code+(detail.isEmpty()?"":" • "+detail));
            }
            return parseResponse(response);
        }finally{
            connection.disconnect();
        }
    }
}
