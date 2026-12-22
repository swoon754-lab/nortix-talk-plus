package com.mnm.app;

import android.content.SharedPreferences;
import org.junit.Test;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import static org.junit.Assert.*;

/** Which preferences survive an account import (Transfer.apply wipes everything else). */
public class TransferPrefsTest {
  /** In-memory editor: commit() applies the staged changes like the real one. */
  static final class FakeEditor implements SharedPreferences.Editor {
    final Map<String,Object> data; final Map<String,Object> staged=new HashMap<>(); boolean cleared;
    FakeEditor(Map<String,Object> data){ this.data=data; }
    public SharedPreferences.Editor putString(String k,String v){ staged.put(k,v); return this; }
    public SharedPreferences.Editor putStringSet(String k,Set<String> v){ staged.put(k,v); return this; }
    public SharedPreferences.Editor putInt(String k,int v){ staged.put(k,v); return this; }
    public SharedPreferences.Editor putLong(String k,long v){ staged.put(k,v); return this; }
    public SharedPreferences.Editor putFloat(String k,float v){ staged.put(k,v); return this; }
    public SharedPreferences.Editor putBoolean(String k,boolean v){ staged.put(k,v); return this; }
    public SharedPreferences.Editor remove(String k){ staged.put(k,null); return this; }
    public SharedPreferences.Editor clear(){ cleared=true; return this; }
    public boolean commit(){ if(cleared) data.clear(); data.putAll(staged); return true; }
    public void apply(){ commit(); }
  }

  static Map<String,Object> phone(){
    Map<String,Object> m=new HashMap<>();
    m.put("pin_s","salt"); m.put("pin_h","hash"); m.put("pin_n",6); m.put("pin_auto",300);
    m.put("did","did123"); m.put("ds_list","{}"); m.put("ds_me","ok");
    m.put("nx_tok","TOKEN"); m.put("nx_bkkey","KEY"); m.put("nx_bksalt","SALT"); m.put("nx_gacc","a@gmail.com"); m.put("nx_bkts",5L);
    m.put("rv_"+"c0541ffe31f362e38453335cb50bd9267749ef5d4d3f6d7527a20287633bda0f",4L);
    m.put("rp_state","NXRP1.x");
    m.put("id","abcabcabcabcabcabcabcabc"); m.put("sk","SECRET"); m.put("name","Anna"); m.put("ssn_peer","ratchet");
    return m; }

  @Test public void localOnlyClassification() {
    for(String k:new String[]{"pin_s","pin_h","pin_n","did","ds_list","ds_me","nx_tok","nx_bkkey","nx_gacc","rv_abc","rp_state"}) assertTrue(k,Transfer.isLocalOnly(k));
    for(String k:new String[]{"id","sk","sp","name","ssn_peer","contacts","didx","pinned","rvx","rpm","nxt"}) assertFalse(k,Transfer.isLocalOnly(k));
  }

  @Test public void anotherAccountKeepsOnlyThisPhonesOwnSettings() {
    Map<String,Object> keep=Transfer.keepOnImport(phone(),"abcabcabcabcabcabcabcabc","111111111111111111111111");
    assertEquals("salt",keep.get("pin_s")); assertEquals("hash",keep.get("pin_h")); assertEquals(6,keep.get("pin_n")); assertEquals(300,keep.get("pin_auto"));
    assertEquals("did123",keep.get("did"));
    assertEquals(4L,keep.get("rv_c0541ffe31f362e38453335cb50bd9267749ef5d4d3f6d7527a20287633bda0f"));
    // the old session token and backup key would be paired with the other account's keys: dropped
    for(String k:new String[]{"nx_tok","nx_bkkey","nx_bksalt","nx_gacc","nx_bkts","ds_list","ds_me","rp_state"}) assertFalse(k,keep.containsKey(k));
    for(String k:new String[]{"id","sk","name","ssn_peer"}) assertFalse(k,keep.containsKey(k));
  }

  @Test public void sameAccountAlsoKeepsSessionAndBackupKey() {
    Map<String,Object> keep=Transfer.keepOnImport(phone(),"abcabcabcabcabcabcabcabc","abcabcabcabcabcabcabcabc");
    for(String k:new String[]{"pin_s","did","nx_tok","nx_bkkey","nx_bksalt","nx_gacc","nx_bkts","ds_list","ds_me","rp_state"}) assertTrue(k,keep.containsKey(k));
    assertEquals("TOKEN",keep.get("nx_tok"));
    assertFalse(keep.containsKey("sk")); assertFalse(keep.containsKey("name"));          // account data comes from the file, not from the phone
  }

  @Test public void unknownCurrentAccountCountsAsAnotherAccount() {
    for(String cur:new String[]{"",null}){
      Map<String,Object> keep=Transfer.keepOnImport(phone(),cur,"");
      assertFalse(keep.containsKey("nx_tok")); assertTrue(keep.containsKey("did")); assertTrue(keep.containsKey("pin_h")); }
    assertFalse(Transfer.keepOnImport(phone(),"x",null).containsKey("nx_tok"));
    assertTrue(Transfer.keepOnImport(null,"x","x").isEmpty());
  }

  @Test public void nullValuesAreSkipped() {
    Map<String,Object> m=phone(); m.put("pin_x",null);
    assertFalse(Transfer.keepOnImport(m,"a","a").containsKey("pin_x"));
  }

  @Test public void importLikeSequenceKeepsLocalPrefsAndDropsTheRest() {
    Map<String,Object> store=phone();                                                        // what Store.p holds before the import
    Map<String,Object> keep=Transfer.keepOnImport(store,"abcabcabcabcabcabcabcabc","222222222222222222222222");
    FakeEditor ed=new FakeEditor(store);
    ed.clear(); ed.putString("id","222222222222222222222222"); ed.putString("name","Imported");  // what the file brings
    Transfer.putAll(ed,keep); ed.commit();
    assertEquals("222222222222222222222222",store.get("id")); assertEquals("Imported",store.get("name"));
    assertNull(store.get("sk")); assertNull(store.get("ssn_peer")); assertNull(store.get("nx_tok")); assertNull(store.get("ds_list"));
    assertEquals("did123",store.get("did")); assertEquals("hash",store.get("pin_h")); assertEquals(6,store.get("pin_n"));
  }

  @Test public void putAllKeepsEveryValueType() {
    Map<String,Object> m=new HashMap<>();
    Set<String> set=new HashSet<>(); set.add("a"); set.add("b");
    m.put("s","x"); m.put("b",true); m.put("i",7); m.put("l",9000000000L); m.put("f",1.5f); m.put("set",set); m.put("junk",new Object());
    Map<String,Object> out=new HashMap<>();
    FakeEditor ed=new FakeEditor(out); Transfer.putAll(ed,m); ed.commit();
    assertEquals("x",out.get("s")); assertEquals(true,out.get("b")); assertEquals(7,out.get("i")); assertEquals(9000000000L,out.get("l"));
    assertEquals(1.5f,(Float)out.get("f"),0f); assertEquals(set,out.get("set")); assertFalse(out.containsKey("junk"));
    assertNotEquals(System.identityHashCode(set),System.identityHashCode(out.get("set")));    // copied, not shared
  }
}
