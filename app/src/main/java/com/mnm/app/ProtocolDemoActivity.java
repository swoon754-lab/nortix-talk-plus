package com.mnm.app;

import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.security.KeyPair;
import java.security.PublicKey;
import java.util.ArrayList;
import java.util.List;

/** Демонстрація протоколу Double Ratchet на реальній криптографії цього застосунку. */
public class ProtocolDemoActivity extends BaseAct {
  LinearLayout col, log;
  final List<String[]> steps = new ArrayList<>();   // {sender, text, keyHex, label}
  int shown = 0;
  Button next;
  TextView status;

  // ---- minimal Double Ratchet (mirrors Ratchet.java / Crypto.java) ----
  static final byte[] Z = new byte[32];
  static final byte[] X3DH = u("signal-demo-x3dh"), CK = u("signal-demo-ck"), MK = u("signal-demo-mk"), RK = u("signal-demo-rk");
  static byte[] u(String s) { return s.getBytes(java.nio.charset.StandardCharsets.UTF_8); }
  static byte[] hex(byte[] b, int n) { try { return Crypto.hex(b, n).getBytes(java.nio.charset.StandardCharsets.UTF_8); } catch (Exception e) { return new byte[0]; } }
  static String hx(byte[] b) { return Crypto.hex(b, 8); }

  static class Side {
    byte[] root, ck; KeyPair dh; PublicKey peerDh;
    Side(byte[] root, KeyPair dh, PublicKey peerDh) { this.root = root; this.dh = dh; this.peerDh = peerDh; this.ck = hkdf(root, CK, 32); }
  }
  static byte[] hkdf(byte[] ikm, byte[] info, int len) { try { return Crypto.hkdf(ikm, Z, info, len); } catch (Exception e) { return new byte[len]; } }
  static byte[] cat(byte[]... p) { return Crypto.cat(p); }
  /** DH ratchet: a fresh ephemeral key advances the root key and resets the sending chain. */
  static void ratchet(Side s) throws Exception {
    KeyPair k = Crypto.genEc();
    s.root = hkdf(cat(s.root, Crypto.ecdh(k.getPrivate(), s.peerDh)), RK, 32);
    s.dh = k;
    s.ck = hkdf(s.root, CK, 32);
  }
  static byte[] msgKey(Side s) {
    byte[] mk = hkdf(s.ck, MK, 32);
    s.ck = hkdf(s.ck, CK, 32);
    return mk;
  }

  @Override protected void onCreate(Bundle b) {
    super.onCreate(b);
    try { buildSteps(); } catch (Exception e) { }

    ScrollView sv = new ScrollView(this); sv.setBackgroundColor(UI.BG); sv.setFillViewport(true);
    col = new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL);
    int p = UI.dp(this, 16); col.setPadding(p, p, p, p);
    sv.addView(col); setContentView(sv);

    col.addView(UI.header(this, Tx.s(this, "Демо: Double Ratchet", "Demo: Double Ratchet")));
    TextView sub = UI.tv(this, Tx.s(this,
      "Double Ratchet (X3DH → кореневий ключ → ланцюг ключів). Кожне повідомлення шифрується власним унікальним ключем.",
      "Double Ratchet (X3DH → root key → key chain). Every message is encrypted with its own unique key."), 14, UI.GRAY, false);
    sub.setPadding(UI.dp(this, 4), UI.dp(this, 4), UI.dp(this, 4), UI.dp(this, 10)); col.addView(sub);

    log = new LinearLayout(this); log.setOrientation(LinearLayout.VERTICAL); col.addView(log);

    status = UI.tv(this, Tx.s(this, "Натисніть «Далі», щоб побачити обмін ключами і повідомлення.", "Press \"Next\" to reveal the key exchange and messages."), 13, UI.ACC, false);
    status.setPadding(UI.dp(this, 4), UI.dp(this, 12), UI.dp(this, 4), UI.dp(this, 8)); col.addView(status);

    next = UI.btn(this, Tx.s(this, "Далі ➜", "Next ➜"), true);
    next.setOnClickListener(v -> reveal());
    col.addView(next, new LinearLayout.LayoutParams(-1, UI.dp(this, 54)));
  }

  void buildSteps() throws Exception {
    // X3DH: Alice has identity + ephemeral, Bob has a prekey.
    KeyPair idA = Crypto.genEc(), ekA = Crypto.genEc(), preB = Crypto.genEc();
    byte[] root = hkdf(cat(Crypto.ecdh(ekA.getPrivate(), preB.getPublic()),
                           Crypto.ecdh(idA.getPrivate(), preB.getPublic())), X3DH, 32);

    steps.add(new String[]{"", "", hx(root), Tx.s(this, "X3DH: спільний кореневий ключ", "X3DH: shared root key")});

    Side alice = new Side(root, ekA, preB.getPublic());
    Side bob = new Side(root, preB, ekA.getPublic());

    // Turn 1 — Alice (DH ratchet + chain)
    ratchet(alice);
    steps.add(msg("Аліса", "Привіт, це секрет?", alice, true));
    steps.add(msg("Аліса", "Тільки між нами.", alice, false));
    // Turn 2 — Bob (DH ratchet on his first reply)
    ratchet(bob); alice.peerDh = bob.dh.getPublic();
    steps.add(msg("Боб", "Привіт! Так, наскрізно зашифровано.", bob, true));
    steps.add(msg("Боб", "Ніхто крім нас не прочитає.", bob, false));
    // Turn 3 — Alice again (new DH ratchet)
    ratchet(alice); bob.peerDh = alice.dh.getPublic();
    steps.add(msg("Аліса", "Кожне повідомлення — новий ключ.", alice, true));
    steps.add(msg("Аліса", "Навіть якщо один ключ вкрадуть, решта — ні (пряма секретність).", alice, false));
  }

  String[] msg(String who, String text, Side s, boolean dhStep) {
    byte[] mk = msgKey(s);
    String label = dhStep ? Tx.s(this, "🔁 DH-ratchet + ланцюг", "🔁 DH ratchet + chain")
                          : Tx.s(this, "⛓ ланцюг (symmetric)", "⛓ chain (symmetric)");
    return new String[]{who, text, hx(mk), label};
  }

  void reveal() {
    if (shown >= steps.size()) return;
    String[] st = steps.get(shown++);
    if (st[0].isEmpty()) {
      addCard("🔑  " + st[3], "X3DH · " + st[2], true);
      status.setText(Tx.s(this, "Кореневий ключ отримано. Далі — ланцюг ключів повідомлень.", "Root key derived. Next — the message key chain."));
    } else {
      addMessage(st[0], st[1], st[2], st[3]);
      status.setText(shown >= steps.size()
        ? Tx.s(this, "Кінець демо. Це спрощена модель справжнього протоколу шифрування.", "End of demo. A simplified model of the real encryption protocol.")
        : Tx.s(this, "Повідомлення №" + shown + " · " + st[3], "Message #" + shown + " · " + st[3]));
    }
    if (shown >= steps.size()) { next.setEnabled(false); next.setText(Tx.s(this, "Готово", "Done")); }
  }

  void addCard(String title, String key, boolean acc) {
    LinearLayout c = UI.card(this); c.setOrientation(LinearLayout.VERTICAL);
    int pd = UI.dp(this, 14); c.setPadding(pd, pd, pd, pd);
    c.addView(UI.tv(this, title, 16, UI.TXT(), true));
    TextView k = UI.tv(this, key, 12, acc ? UI.ACC : UI.GRAY, false);
    k.setTypeface(android.graphics.Typeface.MONOSPACE); k.setPadding(0, UI.dp(this, 6), 0, 0);
    c.addView(k);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.bottomMargin = UI.dp(this, 10);
    log.addView(c, lp);
  }

  void addMessage(String who, String text, String key, String label) {
    boolean me = "Аліса".equals(who);
    LinearLayout r = new LinearLayout(this); r.setOrientation(LinearLayout.HORIZONTAL);
    r.setGravity(me ? Gravity.END : Gravity.START);
    LinearLayout bub = new LinearLayout(this); bub.setOrientation(LinearLayout.VERTICAL);
    bub.setBackground(UI.rr(this, me ? 0xFF1F5C45 : 0xFF2A2A2A, 18));
    int pd = UI.dp(this, 12); bub.setPadding(pd, pd, pd, pd);
    bub.addView(UI.tv(this, who, 12, UI.ACC, true));
    bub.addView(UI.tv(this, text, 16, UI.TXT(), false));
    TextView k = UI.tv(this, "🔑 " + key + "  ·  " + label, 11, UI.GRAY, false);
    k.setTypeface(android.graphics.Typeface.MONOSPACE); k.setPadding(0, UI.dp(this, 6), 0, 0);
    bub.addView(k);
    LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-2, -2);
    bl.leftMargin = UI.dp(this, 40); bl.rightMargin = UI.dp(this, 40);
    r.addView(bub, bl);
    LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2); rl.bottomMargin = UI.dp(this, 10);
    log.addView(r, rl);
  }
}
