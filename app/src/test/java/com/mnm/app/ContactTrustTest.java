package com.mnm.app;

import org.junit.Test;
import java.util.HashMap;
import java.util.Map;
import static org.junit.Assert.*;

public class ContactTrustTest {
  @Test public void flagRoundTrip() {
    Map<String,Long> m=new HashMap<>();
    assertFalse(ContactTrust.isVerified(m,"A")); assertEquals(0L,ContactTrust.verifiedAt(m,"A"));
    ContactTrust.setVerified(m,"A",true,12345L);
    assertTrue(ContactTrust.isVerified(m,"A")); assertEquals(12345L,ContactTrust.verifiedAt(m,"A"));
    ContactTrust.setVerified(m,"A",false,0L);
    assertFalse(ContactTrust.isVerified(m,"A")); assertEquals(0L,ContactTrust.verifiedAt(m,"A"));
  }
  @Test public void oldDataWithoutFieldTolerated() {
    Map<String,Long> m=new HashMap<>();
    ContactTrust.setVerified(m,"OTHER",true,999L);
    assertFalse(ContactTrust.isVerified(m,"A"));
    assertEquals(0L,ContactTrust.verifiedAt(m,"A"));
    assertTrue(ContactTrust.isVerified(m,"OTHER"));
  }
}
