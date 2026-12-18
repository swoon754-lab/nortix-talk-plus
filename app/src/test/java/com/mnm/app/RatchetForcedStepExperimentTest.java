package com.mnm.app;

import org.junit.Test;

import java.security.KeyPair;

import static org.junit.Assert.*;

/** Experiment only: sender does an EXTRA DH step without receiving a new peer public key. */
public class RatchetForcedStepExperimentTest {
  static final long T0 = 1_000_000_000_000L;
  static byte[] u8(String s){ return Crypto.u8(s); }

  static final class Scenario { byte[] bspkPub,bspkPriv,m0,m1,m2; byte[] rcpt;
    Ratchet freshB() throws Exception { Ratchet.Hdr h=Ratchet.parse(m0); Ratchet b=Ratchet.accept(bspkPub,bspkPriv,h.ek,h.dh); b.decrypt(h,m0,rcpt); return b; } }

  static Scenario scenario() throws Exception {
    Ratchet.setClock(() -> T0);
    KeyPair bspk=Crypto.genEc(); byte[] bspkPub=Crypto.rawPub(bspk.getPublic()), bspkPriv=Crypto.rawPriv(bspk.getPrivate());
    KeyPair adh=Crypto.genEc(); byte[] adhPub=Crypto.rawPub(adh.getPublic()), adhPriv=Crypto.rawPriv(adh.getPrivate());
    Ratchet a=Ratchet.initiate(adhPub,adhPriv,bspkPub);
    byte[] rcpt=u8("B");
    Scenario s=new Scenario(); s.bspkPub=bspkPub; s.bspkPriv=bspkPriv; s.rcpt=rcpt;
    s.m0=a.encrypt(rcpt,u8("m0"));
    s.m1=a.encrypt(rcpt,u8("one"));
    a.dhStep(a.dhr);                       // forced extra DH step against B's last known public key
    s.m2=a.encrypt(rcpt,u8("two"));
    return s;
  }

  @Test public void inOrderReceivesM1ThenForcedM2() throws Exception {
    Scenario s=scenario();
    Ratchet b=s.freshB();
    assertArrayEquals(u8("one"), b.decrypt(Ratchet.parse(s.m1), s.m1, s.rcpt));
    try {
      byte[] p=b.decrypt(Ratchet.parse(s.m2), s.m2, s.rcpt);
      fail("UNEXPECTED: forced m2 decrypted as " + new String(p, java.nio.charset.StandardCharsets.UTF_8));
    } catch (Exception expected) { /* hypothesis: forced extra step cannot be mirrored */ }
  }

  @Test public void reverseOrderReceivesForcedM2ThenM1() throws Exception {
    Scenario s=scenario();
    Ratchet b=s.freshB();
    try {
      byte[] p=b.decrypt(Ratchet.parse(s.m2), s.m2, s.rcpt);
      fail("UNEXPECTED: forced m2 decrypted first as " + new String(p, java.nio.charset.StandardCharsets.UTF_8));
    } catch (Exception expected) { /* hypothesis */ }
  }
}
