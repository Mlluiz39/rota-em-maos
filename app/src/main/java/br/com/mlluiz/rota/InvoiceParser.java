package br.com.mlluiz.rota;

import java.util.*;

/**
 * Lê a nota fiscal colada como texto e calcula os totais da conferência.
 * Aceita linhas no formato "Produto;10;12,50", "Produto 10 12,50" ou "10 x 12,50 Produto".
 * Puro, sem Android: é a parte que erra conta, então tem teste próprio.
 */
public final class InvoiceParser {
    private InvoiceParser(){}

    /** Item de uma linha da nota. */
    public record Item(String description,int qty,long unitCents){
        public long total(){return (long)qty*unitCents;}
    }

    public static List<Item> parse(String text){
        List<Item> out=new ArrayList<>();
        if(text==null)return out;
        for(String raw:text.split("\\r?\\n")){
            String line=raw.trim();
            if(line.isEmpty())continue;
            Item item=parseLine(line);
            if(item!=null)out.add(item);
        }
        return out;
    }

    static Item parseLine(String line){
        if(line.contains(";")){
            String[] parts=line.split(";");
            if(parts.length<3)return null;
            String description=parts[0].trim();
            Integer qty=integer(parts[1]);
            Long cents=money(parts[2]);
            if(description.isEmpty()||qty==null||cents==null||qty<=0)return null;
            return new Item(description,qty,cents);
        }
        String normalized=line.replaceAll("\\s+"," ").trim();
        String[] tokens=normalized.split(" ");
        // forma "10 x 12,50 Produto"
        if(tokens.length>=4&&tokens[1].equalsIgnoreCase("x")){
            Integer prefixQty=integer(tokens[0]);
            Long prefixCents=money(tokens[2]);
            String description=String.join(" ",Arrays.copyOfRange(tokens,3,tokens.length)).trim();
            if(prefixQty!=null&&prefixCents!=null&&prefixQty>0&&!description.isEmpty())return new Item(description,prefixQty,prefixCents);
        }
        if(tokens.length<3)return null;
        Long cents=money(tokens[tokens.length-1]);
        Integer qty=null;
        String description;
        if(tokens.length>=3&&tokens[tokens.length-2].equalsIgnoreCase("x")){
            qty=integer(tokens[tokens.length-3]);
            description=String.join(" ",Arrays.copyOf(tokens,tokens.length-3));
        }else{
            qty=integer(tokens[tokens.length-2]);
            description=String.join(" ",Arrays.copyOf(tokens,tokens.length-2));
        }
        if(qty==null||cents==null||qty<=0)return null;
        description=description.trim();
        if(description.isEmpty())return null;
        return new Item(description,qty,cents);
    }

    /** "12,50" → 1250. "1.234,56" → 123456. "12.50" também é aceito. */
    static Long money(String raw){
        if(raw==null)return null;
        String s=raw.trim().replace("R$","").replace(" ","");
        if(s.isEmpty())return null;
        boolean comma=s.contains(",");
        if(comma)s=s.replace(".","").replace(",",".");
        else if(s.chars().filter(c->c=='.').count()>1)return null;
        try{
            double value=Double.parseDouble(s);
            if(!Double.isFinite(value)||value<0||value>1_000_000)return null;
            return Math.round(value*100);
        }catch(NumberFormatException e){return null;}
    }

    static Integer integer(String raw){
        if(raw==null)return null;
        try{return Integer.parseInt(raw.trim());}catch(NumberFormatException e){return null;}
    }

    public static long total(List<Item> items){
        long total=0;
        for(Item item:items)total+=item.total();
        return total;
    }

    /** Valor a pagar considerando o que foi efetivamente entregue de cada item. */
    public static long payable(List<Item> items,List<Integer> delivered){
        long total=0;
        for(int i=0;i<items.size();i++){
            int qty=i<delivered.size()?Math.max(0,delivered.get(i)):items.get(i).qty();
            total+=(long)qty*items.get(i).unitCents();
        }
        return total;
    }

    public static String money(long cents){
        return String.format(new Locale("pt","BR"),"R$ %.2f",cents/100.0);
    }

    /** Diferença entre o faturado e o entregue, para o resumo: "2 de 10". */
    public static String difference(Item item,int delivered){
        int qty=Math.max(0,delivered);
        return qty+"/"+item.qty();
    }
}
