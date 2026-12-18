package com.mnm.app;

import java.util.Map;

/** Pure-Java semantics for the optional per-contact "verifiedAt" safety-number mark. */
public final class ContactTrust {
  private ContactTrust(){}
  public static long verifiedAt(Map<String,Long> m,String id){ if(m==null) return 0L; Long v=m.get(id); return v==null?0L:v.longValue(); }
  public static boolean isVerified(Map<String,Long> m,String id){ return verifiedAt(m,id)>0L; }
  public static void setVerified(Map<String,Long> m,String id,boolean on,long now){ if(m==null||id==null) return; if(on) m.put(id,now); else m.remove(id); }
}
