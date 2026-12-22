package com.mnm.app;

import org.junit.Test;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import static org.junit.Assert.*;

/**
 * Recovery phrase core. The BIP-39 table is the official English vector set (trezor/python-mnemonic vectors.json, passphrase "TREZOR").
 * The HKDF values were computed by an independent Python implementation. No Android classes are needed.
 */
public class RecoveryTest {
  /** entropy hex, mnemonic, BIP-39 seed with passphrase "TREZOR" */
  static final String[][] V = {
    {"00000000000000000000000000000000","abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about","c55257c360c07c72029aebc1b53c05ed0362ada38ead3e3e9efa3708e53495531f09a6987599d18264c1e1c92f2cf141630c7a3c4ab7c81b2f001698e7463b04"},
    {"7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f","legal winner thank year wave sausage worth useful legal winner thank yellow","2e8905819b8723fe2c1d161860e5ee1830318dbf49a83bd451cfb8440c28bd6fa457fe1296106559a3c80937a1c1069be3a3a5bd381ee6260e8d9739fce1f607"},
    {"80808080808080808080808080808080","letter advice cage absurd amount doctor acoustic avoid letter advice cage above","d71de856f81a8acc65e6fc851a38d4d7ec216fd0796d0a6827a3ad6ed5511a30fa280f12eb2e47ed2ac03b5c462a0358d18d69fe4f985ec81778c1b370b652a8"},
    {"ffffffffffffffffffffffffffffffff","zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo wrong","ac27495480225222079d7be181583751e86f571027b0497b5b5d11218e0a8a13332572917f0f8e5a589620c6f15b11c61dee327651a14c34e18231052e48c069"},
    {"000000000000000000000000000000000000000000000000","abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon agent","035895f2f481b1b0f01fcf8c289c794660b289981a78f8106447707fdd9666ca06da5a9a565181599b79f53b844d8a71dd9f439c52a3d7b3e8a79c906ac845fa"},
    {"7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f","legal winner thank year wave sausage worth useful legal winner thank year wave sausage worth useful legal will","f2b94508732bcbacbcc020faefecfc89feafa6649a5491b8c952cede496c214a0c7b3c392d168748f2d4a612bada0753b52a1c7ac53c1e93abd5c6320b9e95dd"},
    {"808080808080808080808080808080808080808080808080","letter advice cage absurd amount doctor acoustic avoid letter advice cage absurd amount doctor acoustic avoid letter always","107d7c02a5aa6f38c58083ff74f04c607c2d2c0ecc55501dadd72d025b751bc27fe913ffb796f841c49b1d33b610cf0e91d3aa239027f5e99fe4ce9e5088cd65"},
    {"ffffffffffffffffffffffffffffffffffffffffffffffff","zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo when","0cd6e5d827bb62eb8fc1e262254223817fd068a74b5b449cc2f667c3f1f985a76379b43348d952e2265b4cd129090758b3e3c2c49103b5051aac2eaeb890a528"},
    {"0000000000000000000000000000000000000000000000000000000000000000","abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon art","bda85446c68413707090a52022edd26a1c9462295029f2e60cd7c4f2bbd3097170af7a4d73245cafa9c3cca8d561a7c3de6f5d4a10be8ed2a5e608d68f92fcc8"},
    {"7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f","legal winner thank year wave sausage worth useful legal winner thank year wave sausage worth useful legal winner thank year wave sausage worth title","bc09fca1804f7e69da93c2f2028eb238c227f2e9dda30cd63699232578480a4021b146ad717fbb7e451ce9eb835f43620bf5c514db0f8add49f5d121449d3e87"},
    {"8080808080808080808080808080808080808080808080808080808080808080","letter advice cage absurd amount doctor acoustic avoid letter advice cage absurd amount doctor acoustic avoid letter advice cage absurd amount doctor acoustic bless","c0c519bd0e91a2ed54357d9d1ebef6f5af218a153624cf4f2da911a0ed8f7a09e2ef61af0aca007096df430022f7a2b6fb91661a9589097069720d015e4e982f"},
    {"ffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff","zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo vote","dd48c104698c30cfe2b6142103248622fb7bb0ff692eebb00089b32d22484e1613912f0a5b694407be899ffd31ed3992c456cdf60f5d4564b8ba3f05a69890ad"},
    {"9e885d952ad362caeb4efe34a8e91bd2","ozone drill grab fiber curtain grace pudding thank cruise elder eight picnic","274ddc525802f7c828d8ef7ddbcdc5304e87ac3535913611fbbfa986d0c9e5476c91689f9c8a54fd55bd38606aa6a8595ad213d4c9c9f9aca3fb217069a41028"},
    {"6610b25967cdcca9d59875f5cb50b0ea75433311869e930b","gravity machine north sort system female filter attitude volume fold club stay feature office ecology stable narrow fog","628c3827a8823298ee685db84f55caa34b5cc195a778e52d45f59bcf75aba68e4d7590e101dc414bc1bbd5737666fbbef35d1f1903953b66624f910feef245ac"},
    {"68a79eaca2324873eacc50cb9c6eca8cc68ea5d936f98787c60c7ebc74e6ce7c","hamster diagram private dutch cause delay private meat slide toddler razor book happy fancy gospel tennis maple dilemma loan word shrug inflict delay length","64c87cde7e12ecf6704ab95bb1408bef047c22db4cc7491c4271d170a1b213d20b385bc1588d9c7b38f1b39d415665b8a9030c9ec653d75e65f847d8fc1fc440"},
    {"c0ba5a8e914111210f2bd131f3d5e08d","scheme spot photo card baby mountain device kick cradle pact join borrow","ea725895aaae8d4c1cf682c1bfd2d358d52ed9f0f0591131b559e2724bb234fca05aa9c02c57407e04ee9dc3b454aa63fbff483a8b11de949624b9f1831a9612"},
    {"6d9be1ee6ebd27a258115aad99b7317b9c8d28b6d76431c3","horn tenant knee talent sponsor spell gate clip pulse soap slush warm silver nephew swap uncle crack brave","fd579828af3da1d32544ce4db5c73d53fc8acc4ddb1e3b251a31179cdb71e853c56d2fcb11aed39898ce6c34b10b5382772db8796e52837b54468aeb312cfc3d"},
    {"9f6a2878b2520799a44ef18bc7df394e7061a224d2c33cd015b157d746869863","panda eyebrow bullet gorilla call smoke muffin taste mesh discover soft ostrich alcohol speed nation flash devote level hobby quick inner drive ghost inside","72be8e052fc4919d2adf28d5306b5474b0069df35b02303de8c1729c9538dbb6fc2d731d5f832193cd9fb6aeecbc469594a70e3dd50811b5067f3b88b28c3e8d"},
    {"23db8160a31d3e0dca3688ed941adbf3","cat swing flag economy stadium alone churn speed unique patch report train","deb5f45449e615feff5640f2e49f933ff51895de3b4381832b3139941c57b59205a42480c52175b6efcffaa58a2503887c1e8b363a707256bdd2b587b46541f5"},
    {"8197a4a47f0425faeaa69deebc05ca29c0a5b5cc76ceacc0","light rule cinnamon wrap drastic word pride squirrel upgrade then income fatal apart sustain crack supply proud access","4cbdff1ca2db800fd61cae72a57475fdc6bab03e441fd63f96dabd1f183ef5b782925f00105f318309a7e9c3ea6967c7801e46c8a58082674c860a37b93eda02"},
    {"066dca1a2bb7e8a1db2832148ce9933eea0f3ac9548d793112d9a95c9407efad","all hour make first leader extend hole alien behind guard gospel lava path output census museum junior mass reopen famous sing advance salt reform","26e975ec644423f4a4c4f4215ef09b4bd7ef924e85d1d17c4cf3f136c2863cf6df0a475045652c57eb5fb41513ca2a2d67722b77e954b4b3fc11f7590449191d"},
    {"f30f8c1da665478f49b001d94c5fc452","vessel ladder alter error federal sibling chat ability sun glass valve picture","2aaa9242daafcee6aa9d7269f17d4efe271e1b9a529178d7dc139cd18747090bf9d60295d0ce74309a78852a9caadf0af48aae1c6253839624076224374bc63f"},
    {"c10ec20dc3cd9f652c7fac2f1230f7a3c828389a14392f05","scissors invite lock maple supreme raw rapid void congress muscle digital elegant little brisk hair mango congress clump","7b4a10be9d98e6cba265566db7f136718e1398c71cb581e1b2f464cac1ceedf4f3e274dc270003c670ad8d02c4558b2f8e39edea2775c9e232c7cb798b069e88"},
    {"f585c11aec520db57dd353c69554b21a89b20fb0650966fa0a9d6f74fd989d8f","void come effort suffer camp survey warrior heavy shoot primary clutch crush open amazing screen patrol group space point ten exist slush involve unfold","01f5bced59dec48e362f2c45b5de68b9fd6c92c6634f44d6d40aab69056506f0e35524a518034ddc1192e1dacd32c1ed3eaa3c3b131c88ed8e7e54c49a5d0998"}
  };
  static final String ABOUT="abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about";
  static final String ART24="abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon art";

  static byte[] unhex(String s){ byte[] o=new byte[s.length()/2]; for(int i=0;i<o.length;i++) o[i]=(byte)Integer.parseInt(s.substring(i*2,i*2+2),16); return o; }

  // ---------------------------------------------------------------- BIP-39
  @Test public void wordlistIsTheOfficialOne() {
    String[] w=Recovery.words();
    assertEquals(2048,w.length);
    assertEquals("abandon",w[0]); assertEquals("zoo",w[2047]);
    assertEquals(2048,new HashSet<>(Arrays.asList(w)).size());
  }

  @Test public void officialVectorsEntropyToMnemonic() {
    for(String[] v:V) assertEquals(v[1],Recovery.fromEntropy(unhex(v[0])));
  }

  @Test public void officialVectorsMnemonicToEntropyAndChecksum() {
    for(String[] v:V){
      assertArrayEquals(v[1],unhex(v[0]),Recovery.entropyOf(v[1],false));
      assertEquals(Recovery.OK,Recovery.parse(Recovery.normalize(v[1]),false,null));
    }
  }

  @Test public void officialVectorsSeed() throws Exception {
    for(String[] v:V) assertEquals(v[1],v[2],Recovery.hex(Recovery.seed(v[1],"TREZOR")));
  }

  @Test public void appAcceptsOnly12And24Words() {
    int n12=0,n24=0;
    for(String[] v:V){
      int c=v[1].split(" ").length;
      if(c==12){ assertTrue(Recovery.validate(v[1])); n12++; }
      else if(c==24){ assertTrue(Recovery.validate(v[1])); n24++; }
      else assertEquals(Recovery.BAD_COUNT,Recovery.check(v[1]));     // 18 words are valid BIP-39 but not offered by the app
    }
    assertTrue(n12>=8&&n24>=8);
  }

  @Test public void wrongChecksumIsRejected() {
    assertEquals(Recovery.OK,Recovery.check(ABOUT));
    String bad=ABOUT.replaceAll("about$","abandon");                       // valid words, wrong last word
    assertEquals(Recovery.BAD_CHECKSUM,Recovery.check(bad));
    assertFalse(Recovery.validate(bad));
    assertEquals(Recovery.BAD_CHECKSUM,Recovery.check(ART24.replaceAll("art$","abandon")));
    // every single-word change of a valid phrase is either a bad word or a bad checksum for most replacements
    String[] w=ABOUT.split(" "); int rejected=0;
    String[] all=Recovery.words();
    for(int i=0;i<64;i++){ String[] x=w.clone(); x[11]=all[i*31]; if(!x[11].equals("about")&&!Recovery.validate(String.join(" ",x))) rejected++; }
    assertTrue(rejected>=55);                                              // checksum is 4 bits: ~1/16 of random last words still pass
  }

  @Test public void unknownWordAndWrongCountAreRejected() {
    assertEquals(Recovery.BAD_WORD,Recovery.check(ABOUT.replace("about","abandn")));
    assertEquals(Recovery.BAD_WORD,Recovery.check(ABOUT.replace("about","about1")));
    assertEquals(Recovery.BAD_COUNT,Recovery.check("abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon"));
    assertEquals(Recovery.BAD_COUNT,Recovery.check(ABOUT+" abandon"));
    assertEquals(Recovery.BAD_COUNT,Recovery.check(""));
    assertEquals(Recovery.BAD_COUNT,Recovery.check("   "));
    assertEquals(Recovery.BAD_COUNT,Recovery.check(null));
    assertFalse(Recovery.validate("about"));
  }

  @Test public void normalizationNfkdCaseAndSpaces() throws Exception {
    Recovery.Keys base=Recovery.derive(ABOUT);
    String shouting=ABOUT.toUpperCase();
    String spaced="  "+ABOUT.replace(" ","   ")+"\n";
    String ideographic=ABOUT.replace(" ","\u3000");                          // U+3000 -> space under NFKD
    String nbsp=ABOUT.replace(" ","\u00a0");
    StringBuilder full=new StringBuilder();                                 // full-width Latin letters -> ASCII under NFKD
    for(char c:ABOUT.toCharArray()) full.append(c==' '?' ':(char)(c-'a'+0xFF41));
    for(String v:new String[]{shouting,spaced,ideographic,nbsp,full.toString()}){
      assertTrue(v,Recovery.validate(v));
      assertEquals(base.lookupHex,Recovery.derive(v).lookupHex);
      assertArrayEquals(base.encKey,Recovery.derive(v).encKey);
    }
  }

  @Test public void generateMakesValidDistinctPhrases() {
    Set<String> seen=new HashSet<>();
    for(int i=0;i<40;i++){
      String a=Recovery.generate(12), b=Recovery.generate(24);
      assertEquals(12,a.split(" ").length); assertEquals(24,b.split(" ").length);
      assertTrue(Recovery.validate(a)); assertTrue(Recovery.validate(b));
      assertTrue(seen.add(a)); assertTrue(seen.add(b));
    }
    try{ Recovery.generate(15); fail(); }catch(IllegalArgumentException e){}
    try{ Recovery.generate(18); fail(); }catch(IllegalArgumentException e){}
  }

  // ---------------------------------------------------------------- derivation
  @Test public void deriveMatchesIndependentImplementation() throws Exception {
    Recovery.Keys k=Recovery.derive(ABOUT);
    assertEquals("c0541ffe31f362e38453335cb50bd9267749ef5d4d3f6d7527a20287633bda0f",k.lookupHex);
    assertEquals("ec75d7928ed2665ef884d5e89200ffac90d4ffbfe0d1c41978c08e7084b54686",Recovery.hex(k.encKey));
    assertEquals("9a1f700520d23b55753a80d008ca0f94ba7d7cc77bf8ec52ef4295daaa31156e",Recovery.hex(k.driveKey));
    assertEquals("5eb00bbddcf069084889a8ab9155568165f5c453ccb85e70811aaed6f6da5fc19a5ac40b389cd370d086206dec8aa6c43daea6690f20ad3d8d48b2d2ce9e38e4",Recovery.hex(Recovery.seed(ABOUT,"")));
    Recovery.Keys k2=Recovery.derive(ART24);
    assertEquals("4561e920d4e140c5f562d4e57b9bc820141163c0af81b75e1dbc00889828e76a",k2.lookupHex);
    assertEquals("a442daa4561284b85618f0c7948582b527938b9dd51f4fa6e0b99040d9325757",Recovery.hex(k2.encKey));
    assertEquals("4d792a053ed2dc6a73d3a81d97b06ae810b3374eb1d77e8ed34555d072b7e335",Recovery.hex(k2.driveKey));
  }

  @Test public void deriveIsStableAndKeysAreIndependent() throws Exception {
    String m=Recovery.generate(12);
    Recovery.Keys a=Recovery.derive(m), b=Recovery.derive(m);
    assertEquals(a.lookupHex,b.lookupHex);
    assertArrayEquals(a.encKey,b.encKey); assertArrayEquals(a.driveKey,b.driveKey);
    assertTrue(Recovery.isLookup(a.lookupHex));
    assertEquals(64,a.lookupHex.length());
    assertEquals(32,a.encKey.length); assertEquals(32,a.driveKey.length);
    assertFalse(Arrays.equals(a.encKey,a.driveKey));
    assertNotEquals(a.lookupHex,Recovery.hex(a.encKey));
    assertNotEquals(a.lookupHex,Recovery.derive(Recovery.generate(12)).lookupHex);
  }

  @Test public void deriveRejectsInvalidPhrase() throws Exception {
    for(String bad:new String[]{ABOUT.replaceAll("about$","abandon"),"abandon","",ABOUT.replace("about","zzzz")}){
      try{ Recovery.derive(bad); fail(bad); }catch(IllegalArgumentException e){ assertEquals("mnemonic",e.getMessage()); }
    }
  }

  @Test public void wipeZeroesTheKeys() throws Exception {
    Recovery.Keys k=Recovery.derive(ABOUT);
    byte[] copy=k.encKey();                       // accessors return copies
    k.wipe();
    assertArrayEquals(new byte[32],k.encKey); assertArrayEquals(new byte[32],k.driveKey);
    assertFalse(Arrays.equals(new byte[32],copy));
  }

  @Test public void lookupFormat() {
    assertTrue(Recovery.isLookup("c0541ffe31f362e38453335cb50bd9267749ef5d4d3f6d7527a20287633bda0f"));
    assertFalse(Recovery.isLookup("C0541ffe31f362e38453335cb50bd9267749ef5d4d3f6d7527a20287633bda0f"));
    assertFalse(Recovery.isLookup("c0541f")); assertFalse(Recovery.isLookup(null));
  }

  // ---------------------------------------------------------------- export envelope
  @Test public void sealOpenRoundtripAndWireLayout() throws Exception {
    Recovery.Keys k=Recovery.derive(ABOUT);
    byte[] plain="{\"prefs\":{\"sk\":[\"s\",\"x\"],\"sp\":[\"s\",\"y\"],\"id\":[\"s\",\"z\"]},\"files\":{}}".getBytes(StandardCharsets.UTF_8);
    byte[] blob=Recovery.seal(plain,k.encKey);
    assertEquals(4+16+12+plain.length+16,blob.length);                              // LQX1 | salt | iv | ct+tag
    assertArrayEquals(new byte[]{'L','Q','X','1'},Arrays.copyOf(blob,4));
    assertArrayEquals(plain,Recovery.open(blob,k.encKey));
    assertFalse(Arrays.equals(blob,Recovery.seal(plain,k.encKey)));                 // fresh salt and iv every time
  }

  @Test public void wrongPhraseCannotOpen() throws Exception {
    Recovery.Keys k=Recovery.derive(ABOUT), other=Recovery.derive(ART24);
    byte[] blob=Recovery.seal("secret".getBytes(StandardCharsets.UTF_8),k.encKey);
    try{ Recovery.open(blob,other.encKey); fail(); }catch(SecurityException e){ assertEquals("pw",e.getMessage()); }
    try{ Recovery.open(blob,k.driveKey); fail(); }catch(SecurityException e){ assertEquals("pw",e.getMessage()); }   // drive key is not the enc key
  }

  @Test public void tamperedBlobIsRejected() throws Exception {
    Recovery.Keys k=Recovery.derive(ABOUT);
    byte[] blob=Recovery.seal(new byte[200],k.encKey);
    for(int pos:new int[]{20,31,32,100,blob.length-1}){                               // iv, ciphertext, tag
      byte[] t=blob.clone(); t[pos]^=1;
      try{ Recovery.open(t,k.encKey); fail("pos "+pos); }catch(SecurityException e){ assertEquals("pw",e.getMessage()); }
    }
    byte[] magic=blob.clone(); magic[0]='X';
    try{ Recovery.open(magic,k.encKey); fail(); }catch(IllegalArgumentException e){ assertEquals("format",e.getMessage()); }
    try{ Recovery.open(Arrays.copyOf(blob,40),k.encKey); fail(); }catch(IllegalArgumentException | SecurityException e){ }
    try{ Recovery.open(Arrays.copyOf(blob,10),k.encKey); fail(); }catch(IllegalArgumentException e){ assertEquals("format",e.getMessage()); }
    try{ Recovery.open(null,k.encKey); fail(); }catch(IllegalArgumentException e){ }
    byte[] cut=Arrays.copyOf(blob,blob.length-1);                                    // truncated tag
    try{ Recovery.open(cut,k.encKey); fail(); }catch(SecurityException e){ }
  }

  @Test public void sealRefusesBadKeys() throws Exception {
    try{ Recovery.seal(new byte[1],new byte[16]); fail(); }catch(IllegalArgumentException e){}
    try{ Transfer.seal(new byte[1],new byte[32],new byte[8]); fail(); }catch(IllegalArgumentException e){}
  }

  // ---------------------------------------------------------------- server messages
  @Test public void messageStringsMatchTheServer() throws Exception {
    String id="a1b2c3d4e5f60718293a4b5c", lk="c0541ffe31f362e38453335cb50bd9267749ef5d4d3f6d7527a20287633bda0f";
    byte[] blob="abc".getBytes(StandardCharsets.UTF_8);
    assertEquals("nx-rec-put|"+id+"|7|"+lk+"|ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad|1766200000123",
        Recovery.putMsg(id,7,lk,blob,1766200000123L));
    assertEquals("nx-rec|"+id+"|0011aabb",Recovery.finishMsg(id,"0011aabb"));
    assertEquals("nx-rec-del|"+id+"|0011aabb",Recovery.delMsg(id,"0011aabb"));
  }

  @Test public void signaturesVerifyAndAreBase64Url() throws Exception {
    KeyPair kp=Crypto.genEc();
    String id=Crypto.idOf(Crypto.rawPub(kp.getPublic()));
    String msg=Recovery.finishMsg(id,"ff00");
    String sig=Recovery.sign(kp.getPrivate(),msg);
    assertTrue(sig.matches("[A-Za-z0-9_-]+"));                                       // no padding, no + / =
    byte[] der=Base64.getUrlDecoder().decode(sig);
    assertEquals(0x30,der[0]&255);                                                    // DER SEQUENCE (what the server verifies)
    assertTrue(Recovery.verify(kp.getPublic(),msg,sig));
    assertFalse(Recovery.verify(kp.getPublic(),Recovery.finishMsg(id,"ff01"),sig));
    assertFalse(Recovery.verify(kp.getPublic(),Recovery.delMsg(id,"ff00"),sig));      // a login signature is no delete signature
    assertFalse(Recovery.verify(Crypto.genEc().getPublic(),msg,sig));
    assertFalse(Recovery.verify(kp.getPublic(),msg,"!!!"));
    assertFalse(Recovery.verify(kp.getPublic(),msg,""));
  }

  @Test public void requestsCarryTheSignedValues() throws Exception {
    KeyPair kp=Crypto.genEc();
    String id=Crypto.idOf(Crypto.rawPub(kp.getPublic()));
    Recovery.Keys k=Recovery.derive(ABOUT);
    byte[] blob=new byte[]{1,2,3,4,5,(byte)0xff,(byte)0xfe};
    Map<String,Object> put=Recovery.putRequest(kp.getPrivate(),id,k,blob,3,1766200000000L);
    assertEquals("rec_put",put.get("op")); assertEquals(k.lookupHex,put.get("lookup"));
    assertEquals(3L,put.get("version")); assertEquals(1766200000000L,put.get("ts"));
    assertArrayEquals(blob,Recovery.unBlobB64((String)put.get("blob")));
    assertTrue(Recovery.verify(kp.getPublic(),Recovery.putMsg(id,3,k.lookupHex,blob,1766200000000L),(String)put.get("sig")));
    assertFalse(((String)put.get("blob")).contains("\n"));
    assertFalse(put.containsKey("seed")||put.containsKey("enc")||put.containsKey("phrase")); // nothing secret goes to the server
    for(Object v:put.values()) assertFalse(String.valueOf(v).contains(Recovery.hex(k.encKey)));

    Map<String,Object> b=Recovery.beginRequest(k,"del");
    assertEquals("rec_begin",b.get("op")); assertEquals("del",b.get("purpose")); assertEquals(k.lookupHex,b.get("lookup"));
    assertEquals("login",Recovery.beginRequest(k,"login").get("purpose"));
    try{ Recovery.beginRequest(k,"x"); fail(); }catch(IllegalArgumentException e){}

    Map<String,Object> f=Recovery.finishRequest(kp.getPrivate(),id,"flow1","00ff","12ab-34cd56","Pixel");
    assertEquals("rec_finish",f.get("op")); assertEquals("flow1",f.get("flow")); assertEquals("12ab34cd56",f.get("code")); assertEquals("Pixel",f.get("device"));
    assertTrue(Recovery.verify(kp.getPublic(),"nx-rec|"+id+"|00ff",(String)f.get("sig")));
    Map<String,Object> d=Recovery.delRequest(kp.getPrivate(),id,"flow2","00ff"," 123456 ");
    assertEquals("rec_del",d.get("op")); assertEquals("123456",d.get("code"));
    assertTrue(Recovery.verify(kp.getPublic(),"nx-rec-del|"+id+"|00ff",(String)d.get("sig")));
    assertFalse(Recovery.verify(kp.getPublic(),"nx-rec|"+id+"|00ff",(String)d.get("sig")));
  }

  @Test public void blobBase64IsStandardWithPadding() {
    byte[] b={(byte)0xfb,(byte)0xff,1};
    assertEquals("+/8B",Recovery.blobB64(b));
    assertEquals("AQI=",Recovery.blobB64(new byte[]{1,2}));
    assertEquals("-_8",Recovery.b64u(new byte[]{(byte)0xfb,(byte)0xff}));
  }
  @Test public void regenFlagIsOnlyAddedOnRetriesAndDoesNotChangeTheSignedText() throws Exception {
    KeyPair kp=Crypto.genEc();
    String id=Crypto.idOf(Crypto.rawPub(kp.getPublic()));
    Recovery.Keys k=Recovery.derive(ABOUT);
    byte[] blob=new byte[]{9,8,7};
    Map<String,Object> plain=Recovery.putRequest(kp.getPrivate(),id,k,blob,2,1766200000000L);
    Map<String,Object> regen=Recovery.putRequest(kp.getPrivate(),id,k,blob,2,1766200000000L,true);
    assertFalse(plain.containsKey("regen_codes"));
    assertEquals(Boolean.TRUE,regen.get("regen_codes"));
    assertEquals(plain.get("lookup"),regen.get("lookup")); assertEquals(plain.get("blob"),regen.get("blob")); assertEquals(plain.get("version"),regen.get("version"));
    String msg=Recovery.putMsg(id,2,k.lookupHex,blob,1766200000000L);
    assertTrue(Recovery.verify(kp.getPublic(),msg,(String)regen.get("sig")));         // same canonical signed string
    assertTrue(Recovery.verify(kp.getPublic(),msg,(String)plain.get("sig")));
    assertFalse(Recovery.putRequest(kp.getPrivate(),id,k,blob,2,1766200000000L,false).containsKey("regen_codes"));
  }
}
