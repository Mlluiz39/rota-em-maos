package br.com.mlluiz.rota;
import java.net.URLEncoder;
import java.io.UnsupportedEncodingException;
import java.util.List;
import java.util.StringJoiner;
/** Coordinates only: customer names, notes and payments never leave through these URLs. */
public final class NavigationLinks {
 public static final int MAX_GOOGLE_STOPS=4;
 private NavigationLinks(){}
 private static String encode(String s){try{return URLEncoder.encode(s,"UTF-8");}catch(UnsupportedEncodingException e){throw new AssertionError(e);}}
 private static String coordinate(double[] p){
  if(p==null||p.length!=2||!TrackRules.validCoordinate(p[0],p[1]))throw new IllegalArgumentException("Localização inválida");return p[0]+","+p[1];
 }
 public static String google(List<double[]> destinations){
  if(destinations==null||destinations.isEmpty()||destinations.size()>MAX_GOOGLE_STOPS)throw new IllegalArgumentException("Envie de 1 a 4 paradas por trecho");
  StringJoiner via=new StringJoiner("|");for(int i=0;i<destinations.size()-1;i++)via.add(coordinate(destinations.get(i)));
  String url="https://www.google.com/maps/dir/?api=1&travelmode=driving&dir_action=navigate&destination="+encode(coordinate(destinations.get(destinations.size()-1)));
  if(destinations.size()>1)url+="&waypoints="+encode(via.toString());return url;
 }
 public static String waze(double lat,double lon){return "https://waze.com/ul?ll="+encode(coordinate(new double[]{lat,lon}))+"&navigate=yes&utm_source=saintdeni_rotas";}
}
