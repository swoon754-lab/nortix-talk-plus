package com.mnm.app;

import org.junit.Test;

import java.security.KeyPair;

import static org.junit.Assert.*;

public class RatchetHygieneTest {
  static final long T0 = 1_000_000_000_000L;
  static byte[] u8(String s){ return Crypto.u8(s); }

  static final class Pair { Ratchet a,b; byte[] rcptB; }

  static Pair establish(final long t) throws Exception {
    Ratchet.setClock(() -> t);
    KeyPair bspk = Crypto.genEc();
    byte[] bspkPub = Crypto.rawPub(bspk.getPublic()), bspkPriv = Crypto.rawPriv(bspk.getPrivate());
    KeyPair adh = Crypto.genEc();
    byte[] adhPub = Crypto.rawPub(adh.getPublic()), adhPriv = Crypto.rawPriv(adh.getPrivate());
    Ratchet a = Ratchet.initiate(adhPub, adhPriv, bspkPub);
    byte[] rcptB = u8("B");
    byte[] m0 = a.encrypt(rcptB, u8("m0"));
    Ratchet.Hdr h = Ratchet.parse(m0);
    Ratchet b = Ratchet.accept(bspkPub, bspkPriv, h.ek, h.dh);
    assertArrayEquals(u8("m0"), b.decrypt(h, m0, rcptB));
    Pair p = new Pair(); p.a=a; p.b=b; p.rcptB=rcptB; return p;
  }

  @Test public void dhStepZeroizesReplacedKeys() throws Exception {
    Pair p = establish(T0);
    byte[] oldDhs = p.a.dhsPriv, oldCks = p.a.cks;
    assertNotNull(oldDhs); assertNotNull(oldCks);
    byte[] reply = p.b.encrypt(u8("A"), u8("r0"));
    Ratchet.Hdr h = Ratchet.parse(reply);
    assertArrayEquals(u8("r0"), p.a.decrypt(h, reply, u8("A")));
    assertNotSame(oldDhs, p.a.dhsPriv);
    for (byte x : oldDhs) assertEquals(0, x);
    for (byte x : oldCks) assertEquals(0, x);
  }

  @Test public void skippedKeyWithinWindowStillDecrypts() throws Exception {
    Pair p = establish(T0);
    byte[] m1 = p.a.encrypt(p.rcptB, u8("one"));
    byte[] m2 = p.a.encrypt(p.rcptB, u8("two"));
    Ratchet.Hdr h2 = Ratchet.parse(m2);
    assertArrayEquals(u8("two"), p.b.decrypt(h2, m2, p.rcptB));   // m1 goes into skipped
    assertTrue(p.b.skipped.size() >= 1);
    Ratchet.Hdr h1 = Ratchet.parse(m1);
    assertArrayEquals(u8("one"), p.b.decrypt(h1, m1, p.rcptB));   // within window
  }

  @Test public void skippedKeysAreDroppedAfterSevenDays() throws Exception {
    Pair p = establish(T0);
    byte[] m1 = p.a.encrypt(p.rcptB, u8("one"));
    byte[] m2 = p.a.encrypt(p.rcptB, u8("two"));
    Ratchet.Hdr h2 = Ratchet.parse(m2);
    assertArrayEquals(u8("two"), p.b.decrypt(h2, m2, p.rcptB));
    assertTrue(p.b.skipped.size() >= 1);

    Ratchet.setClock(() -> T0 + 8L*24*3600*1000);   // 8 days later
    p.b.pruneSkipped();
    assertTrue(p.b.skipped.isEmpty());
    Ratchet.Hdr h1 = Ratchet.parse(m1);
    assertThrows(Exception.class, () -> p.b.decrypt(h1, m1, p.rcptB));  // age-expired key is gone
  }

  @Test public void skippedKeysAreBoundedByCount() throws Exception {
    Pair p = establish(T0);
    p.b.skip(p.b.nr + 1000);
    p.b.skip(p.b.nr + 1000);
    p.b.skip(p.b.nr + 1000);
    assertEquals(Ratchet.MAX_KEEP, p.b.skipped.size());
  }
}
