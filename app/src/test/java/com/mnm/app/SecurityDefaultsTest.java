package com.mnm.app;

import org.junit.Test;
import static org.junit.Assert.*;

public class SecurityDefaultsTest {
  private static final String LAN="candidate:1 1 UDP 2122252543 192.168.1.20 51234 typ host";
  private static final String PUBLIC="candidate:1 1 UDP 2122252543 203.0.113.20 51234 typ host";
  private static final String SRFLX="candidate:2 1 UDP 1686052607 198.51.100.7 62000 typ srflx raddr 192.168.1.20 rport 51234";
  private static final String RELAY="candidate:3 1 UDP 16777215 198.51.100.8 3478 typ relay raddr 198.51.100.9 rport 50000";

  @Test public void localAddressClassification() {
    assertTrue(Net.lanHost("192.168.1.5"));
    assertTrue(Net.lanHost("10.0.0.7"));
    assertTrue(Net.lanHost("172.16.4.2"));
    assertTrue(Net.lanHost("fd00::1"));
    assertFalse(Net.lanHost("203.0.113.5"));
    assertFalse(Net.lanHost("8.8.8.8"));
  }

  @Test public void offlineLanOnlySendsLocalHostCandidates() {
    assertTrue(Net.outgoingCandidate(LAN,false,true));
    assertFalse(Net.outgoingCandidate(PUBLIC,false,true));
    assertFalse(Net.outgoingCandidate(SRFLX,false,false));
    assertFalse(Net.outgoingCandidate(RELAY,false,true));
  }

  @Test public void relayIsActiveOnlyWithTurn() {
    assertFalse(Net.relayActive(true,false));
    assertTrue(Net.relayActive(true,true));
    assertFalse(Net.relayActive(false,true));
  }

  @Test public void relayOnlyNeverSendsHostOrServerReflexiveCandidates() {
    assertTrue(Net.outgoingCandidate(RELAY,true,true));
    assertFalse(Net.outgoingCandidate(LAN,true,true));
    assertFalse(Net.outgoingCandidate(PUBLIC,true,true));
    assertFalse(Net.outgoingCandidate(SRFLX,true,true));
  }

  @Test public void explicitP2pOptInAllowsAllCandidates() {
    assertTrue(Net.outgoingCandidate(LAN,true,false));
    assertTrue(Net.outgoingCandidate(PUBLIC,true,false));
    assertTrue(Net.outgoingCandidate(SRFLX,true,false));
    assertTrue(Net.outgoingCandidate(RELAY,true,false));
  }

  @Test public void malformedCandidatesAreRejected() {
    assertFalse(Net.outgoingCandidate(null,true,false));
    assertFalse(Net.outgoingCandidate("",true,false));
    assertFalse(Net.outgoingCandidate("garbage",true,false));
    assertFalse(Net.outgoingCandidate("candidate:1 1 UDP",true,false));
  }
}
