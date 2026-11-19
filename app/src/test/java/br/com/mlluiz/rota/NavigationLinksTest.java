package br.com.mlluiz.rota;
import org.junit.Test;
import static org.junit.Assert.*;
import java.net.URI;
import java.net.URLDecoder;
import java.util.*;
public class NavigationLinksTest {
 private String decoded(String url) throws Exception{return URLDecoder.decode(URI.create(url).getRawQuery(),"UTF-8");}
 @Test public void googleUsesLiveOriginAndCorrectDestination() throws Exception {
  String q=decoded(NavigationLinks.google(Collections.singletonList(new double[]{-23.6,-46.4})));
  assertTrue(q.contains("destination=-23.6,-46.4"));assertTrue(q.contains("dir_action=navigate"));assertFalse(q.contains("origin="));assertFalse(q.contains("waypoints="));
 }
 @Test public void multipleStopsPreserveOrder() throws Exception {
  String q=decoded(NavigationLinks.google(List.of(new double[]{1,2},new double[]{3,4},new double[]{5,6},new double[]{7,8})));
  assertTrue(q.contains("waypoints=1.0,2.0|3.0,4.0|5.0,6.0"));assertTrue(q.contains("destination=7.0,8.0"));
 }
 @Test public void rejectsExcessStops(){try{NavigationLinks.google(Collections.nCopies(5,new double[]{1,2}));fail();}catch(IllegalArgumentException expected){}}
 @Test public void wazeUsesLatitudeLongitude() throws Exception {
  String url=NavigationLinks.waze(-23.6,-46.4);assertEquals("waze.com",URI.create(url).getHost());assertTrue(decoded(url).contains("ll=-23.6,-46.4"));assertTrue(decoded(url).contains("navigate=yes"));
 }
 @Test public void rejectsInvalidCoordinates(){try{NavigationLinks.waze(Double.NaN,0);fail();}catch(IllegalArgumentException expected){}}
}
