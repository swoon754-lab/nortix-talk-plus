package com.mnm.app;

import org.junit.Test;
import java.util.Arrays;
import java.util.Random;
import static org.junit.Assert.*;

/** The unfinished-registration record that keeps a phrase setup resumable after the app was killed. */
public class RecPendingTest {
  static final String UID="a1b2c3d4e5f60718293a4b5c";
  static final long T0=1766200000000L;

  static RecPending sample() throws Exception {
    Recovery.Keys k=Recovery.derive(RecoveryTest.ABOUT);
    return RecPending.create("anna@example.com","Anna Ü","a1b2c3d4e5f60718293a4b5c","tok-123_ABC",k,false,T0); }

  @Test public void encodeDecodeRoundtrip() throws Exception {
    RecPending p=sample().attempted(3).done();
    RecPending q=RecPending.decode(p.encode());
    assertNotNull(q);
    assertEquals("anna@example.com",q.email); assertEquals("Anna Ü",q.name); assertEquals(UID,q.uid); assertEquals("tok-123_ABC",q.tok);
    assertEquals(p.lookup,q.lookup); assertArrayEquals(p.enc,q.enc); assertArrayEquals(p.drive,q.drive);
    assertEquals(3,q.version); assertEquals(1,q.attempt); assertEquals(T0,q.created); assertFalse(q.migrate); assertTrue(q.putDone);
    RecPending m=RecPending.create("","",UID,"t",Recovery.derive(RecoveryTest.ABOUT),true,T0);
    assertTrue(RecPending.decode(m.encode()).migrate);
    assertEquals("",RecPending.decode(m.encode()).email);
  }

  @Test public void decodeRejectsEverythingMalformed() throws Exception {
    String good=sample().encode();
    assertNotNull(RecPending.decode(good));
    String[] bad={null,"","x","NXRP1","NXRP1.","NXRP2"+good.substring(5),good.substring(0,good.length()-5),good+".AA",good.replace('.','|'),
      good.replace("NXRP1.","NXRP1.!!!."),"{\"json\":true}"};
    for(String b:bad) assertNull(String.valueOf(b),RecPending.decode(b));
    // single fields replaced by invalid values
    String[] f=good.split("\\.");
    int[] idx={3,5,6,7,8,9,10,11,12};
    String[] junk={"AAAA","AAAA","AAAA","LTE","LTE","LTE","Mg","Mg","LTE"};
    for(int i=0;i<idx.length;i++){ String[] g=f.clone(); g[idx[i]]=junk[i]; assertNull("field "+idx[i],RecPending.decode(String.join(".",g))); }
  }

  @Test public void decodeNeverThrowsOnRandomInput() {
    Random r=new Random(7);
    String alphabet="NXRP1.abcdefABCDEF0123456789_-=|";
    for(int n=0;n<3000;n++){ StringBuilder sb=new StringBuilder(r.nextBoolean()?"NXRP1.":""); int len=r.nextInt(200); for(int i=0;i<len;i++) sb.append(alphabet.charAt(r.nextInt(alphabet.length()))); RecPending.decode(sb.toString()); }
  }

  @Test public void versionAndRegenRules() throws Exception {
    RecPending p=sample();
    assertEquals(1,p.nextVersion()); assertFalse(p.regen());                  // first put: plain, canonical
    RecPending a=p.attempted(p.nextVersion());                                // recorded BEFORE the request is sent
    assertEquals(1,a.version); assertEquals(1,a.attempt);
    assertEquals(2,a.nextVersion()); assertTrue(a.regen());                   // a retry may follow an unanswered put: ask for new codes
    RecPending b=a.attempted(a.nextVersion());
    assertEquals(2,b.version); assertEquals(2,b.attempt); assertTrue(b.regen());
    assertEquals(0,p.attempt); assertEquals(0,p.version);                     // immutable
    assertEquals("new",p.withToken("new").tok); assertEquals(p.version,p.withToken("new").version);
    assertTrue(p.done().putDone); assertTrue(p.done().regen()); assertFalse(p.putDone);
  }

  @Test public void resumeDecisions() throws Exception {
    RecPending reg=sample();
    RecPending mig=RecPending.create("",null,UID,"t",Recovery.derive(RecoveryTest.ABOUT),true,T0);
    assertEquals(RecPending.NONE,RecPending.resumeAction(null,false));
    assertEquals(RecPending.NONE,RecPending.resumeAction(null,true));
    assertEquals(RecPending.RETRY_PUT,RecPending.resumeAction(reg,false));
    assertEquals(RecPending.RETRY_PUT,RecPending.resumeAction(mig,false));
    assertEquals(RecPending.REREGISTER,RecPending.resumeAction(reg,true));    // new account, session gone: register again with the same key
    assertEquals(RecPending.NONE,RecPending.resumeAction(mig,true));          // old account has a password: normal sign-in
  }

  @Test public void expiry() throws Exception {
    RecPending p=sample();
    assertFalse(p.expired(T0)); assertFalse(p.expired(T0+RecPending.MAX_AGE_MS)); assertTrue(p.expired(T0+RecPending.MAX_AGE_MS+1));
  }

  @Test public void keysAreCopiesAndWipeWorks() throws Exception {
    RecPending p=sample();
    Recovery.Keys k=p.keys();
    assertEquals(p.lookup,k.lookupHex); assertArrayEquals(p.enc,k.encKey());
    assertEquals(Recovery.derive(RecoveryTest.ABOUT).lookupHex,k.lookupHex);
    k.wipe(); assertFalse(Arrays.equals(new byte[32],p.enc));                  // wiping the copy does not touch the record
    p.wipe(); assertArrayEquals(new byte[32],p.enc); assertArrayEquals(new byte[32],p.drive);
  }

  @Test public void recordHoldsNoPhrase() throws Exception {
    String enc=sample().encode();
    for(String w:RecoveryTest.ABOUT.split(" ")) if(w.equals("about")) assertFalse(enc.contains(w+" "));
    assertFalse(enc.contains("abandon"));
    assertTrue(enc.startsWith("NXRP1."));
  }
}
