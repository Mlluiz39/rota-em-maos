package br.com.mlluiz.rota;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

/** Matemática de embalagens: telas de 25 e de 30 nunca se misturam e caixa não vira pão. */
public class ContainersTest {
 @Test public void countsBreadsSeparatelyPerTrayType(){
  assertEquals(200,Containers.breads(Containers.TELA25,8));
  assertEquals(240,Containers.breads(Containers.TELA30,8));
  Map<String,Integer> load=Map.of(Containers.TELA25,8,Containers.TELA30,8,Containers.CAIXA,2);
  assertEquals(440,Containers.totalBreads(load));
  assertEquals("2 caixas, 8 telas de 25 (200 pães), 8 telas de 30 (240 pães)",Containers.summary(load));
  assertEquals(16,load.get(Containers.TELA25)+load.get(Containers.TELA30));
 }
 @Test public void boxesNeverBecomeBreads(){
  assertEquals(0,Containers.breadsPer(Containers.CAIXA));
  assertEquals(0,Containers.breads(Containers.CAIXA,3));
  assertFalse(Containers.carriesBread(Containers.CAIXA));
  assertEquals("",Containers.breadsLabel(Containers.CAIXA,9));
 }
 @Test public void balanceFollowsOpeningLeftCollectedAdjust(){
  assertEquals(6,Containers.balance(4,5,3,0));
  assertEquals(0,Containers.balance(0,0,0,0));
  assertEquals(-1,Containers.balance(0,0,1,0));
  assertEquals(3,Containers.remaining(8,5));
  assertEquals(0,Containers.remaining(5,8));
 }
 @Test public void divergenceOnlyWhenCountedDiffers(){
  assertEquals("",Containers.divergence(Containers.TELA25,2,2));
  assertEquals("",Containers.divergence(Containers.TELA25,2,null));
  assertTrue(Containers.divergence(Containers.TELA25,2,0).contains("faltam 2"));
  assertTrue(Containers.divergence(Containers.TELA25,2,5).contains("sobram 3"));
 }
 @Test public void statusAndKindsAreValidated(){
  assertTrue(Containers.needsReturn("closed"));
  assertTrue(Containers.needsReturn("partial"));
  assertFalse(Containers.needsReturn("done"));
  Containers.check(Containers.TELA30);Containers.checkKind("opening");Containers.checkStatus("later");
  assertThrows(IllegalArgumentException.class,()->Containers.check("saco"));
  assertThrows(IllegalArgumentException.class,()->Containers.checkKind("emprestimo"));
  assertThrows(IllegalArgumentException.class,()->Containers.checkStatus("talvez"));
 }
}
