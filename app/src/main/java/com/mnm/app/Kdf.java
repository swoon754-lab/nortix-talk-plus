package com.mnm.app;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import javax.crypto.Mac;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/** PBKDF2-HMAC-SHA256 on every Android version (the platform provider only has it from API 26; no SHA-1 fallback). */
final class Kdf {
  private Kdf(){}
  static byte[] pbkdf2(String secret,byte[] salt,int iter,int bytes) throws Exception {
    char[] pw=secret.toCharArray();
    try{
      try{ return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(new PBEKeySpec(pw,salt,iter,bytes*8)).getEncoded(); }
      catch(java.security.NoSuchAlgorithmException na){ return manual(secret.getBytes(StandardCharsets.UTF_8),salt,iter,bytes); }
    } finally { Arrays.fill(pw,'\0'); }
  }
  /** RFC 8018 PBKDF2 with HmacSHA256 (identical output to the platform implementation for UTF-8 secrets). */
  static byte[] manual(byte[] pw,byte[] salt,int iter,int bytes) throws Exception {
    Mac m=Mac.getInstance("HmacSHA256"); m.init(new SecretKeySpec(pw.length==0?new byte[1]:pw,"HmacSHA256"));
    byte[] out=new byte[bytes]; int hl=m.getMacLength(), blocks=(bytes+hl-1)/hl;
    for(int b=1;b<=blocks;b++){
      m.update(salt); m.update(new byte[]{(byte)(b>>>24),(byte)(b>>>16),(byte)(b>>>8),(byte)b});
      byte[] u=m.doFinal(), t=u.clone();
      for(int i=1;i<iter;i++){ u=m.doFinal(u); for(int j=0;j<t.length;j++) t[j]^=u[j]; }
      System.arraycopy(t,0,out,(b-1)*hl,Math.min(hl,bytes-(b-1)*hl)); }
    return out; }
}
