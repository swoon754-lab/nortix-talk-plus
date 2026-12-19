package com.mnm.app;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ColorMatrix;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/**
 * Pro Photo Studio Activity — 8 full editing tabs:
 * 1. Crop & Transform (6 aspect ratios, -90/+90 rotate, Flip H/V, Smooth straighten -45..+45)
 * 2. Light & Color Adjustments (7 sliders: Brightness, Contrast, Saturation, Warmth, Tint, Vignette, Fade)
 * 3. 16 Pro Filters
 * 4. 6 Brushes & Censor (Pen, Marker, Neon, Dashed, Pixelate Censor, Eraser + 14 colors + Gradient)
 * 5. 5 Shapes (Arrow, Rect, Filled Rect, Circle, Line)
 * 6. Rich Text (4 background styles + 4 fonts + 14 colors)
 * 7. 36 Emoji Stickers
 * 8. Photo Overlay & 6 Frames + Undo / Redo
 */
public class PhotoEditActivity extends BaseAct {
  @Override protected boolean canRecreate(){ return false; }
  EditorView ev; String outPath; Bitmap bmp;
  TextView[] asp = new TextView[6];
  TextView[] tabViews = new TextView[10];
  int outPct=100, outQ=92;      // output size (% of the edited picture) and JPEG quality
  LinearLayout subPanel;
  TextView undoBtn, redoBtn, resetViewBtn;
  int curFilterIdx = 0;

  static final int[] COLORS = {
    0xFFFFFFFF, 0xFF000000, 0xFFFF5C5C, 0xFFFF9F43, 0xFFFFD93D, 0xFF3DF0A6, 0xFF2DD4BF,
    0xFF3BBDFA, 0xFF5C7CFA, 0xFFB388FF, 0xFFFF6FA5, 0xFFE84393, 0xFFA29BFE, 0xFF8E8E93
  };
  static final float[] RATIOS = {0f, 1f, 4f/3f, 3f/4f, 16f/9f, 9f/16f};
  static final String[] RN = {null, "1:1", "4:3", "3:4", "16:9", "9:16"};
  static final String[] STICKERS = {
    "🔥","❤️","⚡","⭐","🎉","😎","😂","😍","🤩","🥳","👑","💎",
    "🚀","💯","✅","❌","⚠️","🔒","🔑","🛡️","🎯","💡","🎵","🎧",
    "📸","🎬","🌍","☀️","🌙","🌈","❄️","🍀","🍕","☕","🎁","🏆"
  };

  ActivityResultLauncher<String> pickStickerPhoto = registerForActivityResult(
    new ActivityResultContracts.GetContent(), this::onStickerPhotoPicked
  );

  @Override protected void onCreate(Bundle b){
    super.onCreate(b);
    outPath = getIntent().getStringExtra("out");
    String in = getIntent().getStringExtra("in");
    bmp = load(in);
    if(bmp == null || outPath == null){ finish(); return; }

    LinearLayout root = new LinearLayout(this);
    root.setOrientation(LinearLayout.VERTICAL);
    root.setBackgroundColor(0xFF0F0F0F);

    // Top action bar
    LinearLayout top = new LinearLayout(this);
    top.setGravity(Gravity.CENTER_VERTICAL);
    top.setPadding(UI.dp(this,12), UI.dp(this,8), UI.dp(this,12), UI.dp(this,8));

    TextView x = UI.tv(this, "✕", 24, UI.WHITE, true);
    x.setPadding(UI.dp(this,10), UI.dp(this,6), UI.dp(this,14), UI.dp(this,6));
    x.setOnClickListener(v -> { setResult(RESULT_CANCELED); finish(); });
    top.addView(x);

    undoBtn = UI.tv(this, "↶", 18, 0x88FFFFFF, true);
    undoBtn.setPadding(UI.dp(this,12), UI.dp(this,6), UI.dp(this,12), UI.dp(this,6));
    undoBtn.setBackground(UI.rr(this, 0x22FFFFFF, 16));
    undoBtn.setOnClickListener(v -> { ev.undo(); updateUndoBtn(); });
    top.addView(undoBtn);

    redoBtn = UI.tv(this, "↷", 18, 0x88FFFFFF, true);
    redoBtn.setPadding(UI.dp(this,12), UI.dp(this,6), UI.dp(this,12), UI.dp(this,6));
    redoBtn.setBackground(UI.rr(this, 0x22FFFFFF, 16));
    LinearLayout.LayoutParams rdlp = new LinearLayout.LayoutParams(-2,-2); rdlp.leftMargin = UI.dp(this, 6);
    redoBtn.setLayoutParams(rdlp);
    redoBtn.setOnClickListener(v -> { ev.redo(); updateUndoBtn(); });
    top.addView(redoBtn);

    TextView rot = UI.tv(this, "↷ 90°", 14, UI.WHITE, true);
    rot.setPadding(UI.dp(this,12), UI.dp(this,6), UI.dp(this,12), UI.dp(this,6));
    rot.setBackground(UI.rr(this, 0x22FFFFFF, 16));
    LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-2,-2); rlp.leftMargin = UI.dp(this, 6);
    rot.setLayoutParams(rlp);
    rot.setOnClickListener(v -> ev.rotate90());
    top.addView(rot);

    resetViewBtn = UI.tv(this, "1:1", 14, UI.ACC, true);
    resetViewBtn.setPadding(UI.dp(this,10), UI.dp(this,6), UI.dp(this,10), UI.dp(this,6));
    resetViewBtn.setBackground(UI.rr(this, 0x333DF0A6, 16));
    LinearLayout.LayoutParams zlp = new LinearLayout.LayoutParams(-2,-2); zlp.leftMargin = UI.dp(this, 6);
    resetViewBtn.setLayoutParams(zlp);
    resetViewBtn.setVisibility(View.GONE);
    resetViewBtn.setOnClickListener(v -> ev.resetView());
    top.addView(resetViewBtn);

    top.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));

    TextView ok = UI.circle(this, "✔", true, 46);
    ok.setOnClickListener(v -> done());
    top.addView(ok);
    root.addView(top);

    ev = new EditorView(this);
    ev.setBitmap(bmp);
    ev.tl = this::textActions;
    ev.sl = this::stickerActions;
    ev.onChange = this::updateUndoBtn;
    root.addView(ev, new LinearLayout.LayoutParams(-1, 0, 1));

    LinearLayout bottomBar = new LinearLayout(this);
    bottomBar.setOrientation(LinearLayout.VERTICAL);
    bottomBar.setBackgroundColor(0xFF181818);
    bottomBar.setPadding(UI.dp(this,10), UI.dp(this,8), UI.dp(this,10), UI.dp(this,12));

    ScrollView subScroll = new ScrollView(this);
    subPanel = new LinearLayout(this);
    subPanel.setOrientation(LinearLayout.VERTICAL);
    subPanel.setPadding(0, 0, 0, UI.dp(this, 6));
    subScroll.addView(subPanel);
    LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
    bottomBar.addView(subScroll, slp);

    HorizontalScrollView tabScroll = new HorizontalScrollView(this);
    tabScroll.setHorizontalScrollBarEnabled(false);
    LinearLayout tabs = new LinearLayout(this);
    tabs.setOrientation(LinearLayout.HORIZONTAL);
    tabs.setGravity(Gravity.CENTER_VERTICAL);

    int[] tabIcons = {
      EditorView.T_CROP, EditorView.T_ADJUST, EditorView.T_FILTER, EditorView.T_DRAW,
      EditorView.T_SHAPE, EditorView.T_TEXT, EditorView.T_STICKER, EditorView.T_PHOTO, EditorView.T_GRAD, EditorView.T_SIZE
    };
    String[] tabTitles = {
      getString(R.string.crop),
      Tx.s(this, "☀ Світло", "☀ Adjust"),
      "⚡ " + getString(R.string.filters),
      "✎ " + getString(R.string.draw),
      Tx.s(this, "→ Фігури", "→ Shapes"),
      "Aa " + getString(R.string.add_text),
      Tx.s(this, "⭐ Стікери", "⭐ Stickers"),
      "🖼 " + Tx.s(this, "Фото і рамки", "Photo & Frames"),
      "🌈 " + Tx.s(this, "Градієнт", "Gradient"),
      "⤡ " + Tx.s(this, "Розмір", "Size")
    };

    for(int i=0; i<tabIcons.length; i++){
      final int idx = tabIcons[i];
      TextView tv = UI.tv(this, tabTitles[i], 13.5f, UI.WHITE, true);
      tv.setGravity(Gravity.CENTER);
      tv.setPadding(UI.dp(this, 13), UI.dp(this, 8), UI.dp(this, 13), UI.dp(this, 8));
      tv.setOnClickListener(v -> selectTab(idx));
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
      lp.rightMargin = UI.dp(this, 6);
      tabs.addView(tv, lp);
      tabViews[i] = tv;
    }
    tabScroll.addView(tabs);
    bottomBar.addView(tabScroll);

    root.addView(bottomBar);
    setContentView(root);

    selectTab(EditorView.T_ADJUST);
    updateUndoBtn();
  }

  void updateUndoBtn(){
    if(undoBtn == null || ev == null) return;
    boolean u = ev.canUndo(), r = ev.canRedo();
    undoBtn.setTextColor(u ? UI.WHITE : 0x55FFFFFF); undoBtn.setEnabled(u);
    if(redoBtn != null){ redoBtn.setTextColor(r ? UI.WHITE : 0x55FFFFFF); redoBtn.setEnabled(r); }
    if(resetViewBtn != null) resetViewBtn.setVisibility(ev.isTransformed() ? View.VISIBLE : View.GONE);
  }

  void selectTab(int t){
    ev.setTool(t);
    int[] tabIndices = {
      EditorView.T_CROP, EditorView.T_ADJUST, EditorView.T_FILTER, EditorView.T_DRAW,
      EditorView.T_SHAPE, EditorView.T_TEXT, EditorView.T_STICKER, EditorView.T_PHOTO, EditorView.T_GRAD, EditorView.T_SIZE
    };
    for(int i=0; i<tabIndices.length; i++){
      boolean sel = (tabIndices[i] == t);
      tabViews[i].setBackground(sel ? UI.rr(this, UI.ACCD, 16) : UI.ring(this, 0xFF333333, 16, 1));
      tabViews[i].setTextColor(sel ? UI.ACC : UI.WHITE);
    }
    subPanel.removeAllViews();
    switch(t){
      case EditorView.T_CROP: buildCropSub(); break;
      case EditorView.T_ADJUST: buildAdjustSub(); break;
      case EditorView.T_FILTER: buildFilterSub(); break;
      case EditorView.T_DRAW: buildDrawSub(); break;
      case EditorView.T_SHAPE: buildShapeSub(); break;
      case EditorView.T_TEXT: buildTextSub(); break;
      case EditorView.T_STICKER: buildStickerSub(); break;
      case EditorView.T_PHOTO: buildPhotoSub(); break;
      case EditorView.T_GRAD: buildGradSub(); break;
      case EditorView.T_SIZE: buildSizeSub(); break;
    }
  }

  void addSlider(LinearLayout parent, String label, int min, int max, int curVal, final java.util.function.IntConsumer cb){
    LinearLayout r = new LinearLayout(this);
    r.setGravity(Gravity.CENTER_VERTICAL);
    r.setPadding(0, UI.dp(this, 2), 0, UI.dp(this, 2));
    final TextView lbl = UI.tv(this, label + ": " + curVal, 12.5f, UI.GRAY, false);
    lbl.setMinWidth(UI.dp(this, 128));
    r.addView(lbl);
    SeekBar sb = new SeekBar(this);
    sb.setMax(max - min);
    sb.setProgress(curVal - min);
    sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
      public void onProgressChanged(SeekBar s, int p, boolean fromUser){
        int v = min + p;
        lbl.setText(label + ": " + v);
        cb.accept(v);
      }
      public void onStartTrackingTouch(SeekBar s){}
      public void onStopTrackingTouch(SeekBar s){}
    });
    r.addView(sb, new LinearLayout.LayoutParams(0, -2, 1));
    parent.addView(r);
  }

  void buildCropSub(){
    HorizontalScrollView hs = new HorizontalScrollView(this);
    hs.setHorizontalScrollBarEnabled(false);
    LinearLayout r = new LinearLayout(this);
    r.setGravity(Gravity.CENTER_VERTICAL);
    for(int i=0; i<RATIOS.length; i++){
      final int k = i;
      TextView t = UI.tv(this, i==0 ? getString(R.string.crop_free) : RN[i], 13, UI.WHITE, true);
      t.setGravity(Gravity.CENTER);
      t.setPadding(UI.dp(this, 12), UI.dp(this, 6), UI.dp(this, 12), UI.dp(this, 6));
      t.setOnClickListener(v -> pickAspect(k));
      asp[i] = t;
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
      lp.rightMargin = UI.dp(this, 6);
      r.addView(t, lp);
    }
    TextView fh = chipBtn("⇆ Flip H", ev.flipH, () -> { ev.flipH = !ev.flipH; ev.changed(); selectTab(EditorView.T_CROP); });
    TextView fv = chipBtn("⇅ Flip V", ev.flipV, () -> { ev.flipV = !ev.flipV; ev.changed(); selectTab(EditorView.T_CROP); });
    r.addView(fh); r.addView(fv);
    hs.addView(r);
    subPanel.addView(hs);
    pickAspect(0);
    addSlider(subPanel, Tx.s(this, "Кут (°)", "Angle (°)"), -45, 45, Math.round(ev.rotFine), v -> { ev.rotFine = v; ev.invalidate(); });
  }

  TextView chipBtn(String text, boolean on, Runnable click){
    TextView t = UI.tv(this, text, 13, on ? UI.ACC : UI.WHITE, true);
    t.setPadding(UI.dp(this, 11), UI.dp(this, 6), UI.dp(this, 11), UI.dp(this, 6));
    t.setBackground(on ? UI.rr(this, UI.ACCD, 14) : UI.ring(this, 0xFF444444, 14, 1));
    t.setOnClickListener(v -> click.run());
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
    lp.rightMargin = UI.dp(this, 6);
    t.setLayoutParams(lp);
    return t;
  }

  void pickAspect(int k){
    ev.setAspect(RATIOS[k]);
    for(int i=0; i<asp.length; i++){
      if(asp[i] != null){
        asp[i].setBackground(i==k ? UI.rr(this, UI.ACC, 14) : UI.ring(this, 0xFF444444, 14, 1));
        asp[i].setTextColor(i==k ? UI.DARKTXT : UI.WHITE);
      }
    }
  }

  void buildAdjustSub(){
    LinearLayout box = new LinearLayout(this);
    box.setOrientation(LinearLayout.VERTICAL);
    addSlider(box, Tx.s(this, "Яскравість", "Brightness"), -80, 80, ev.adjBright, v -> { ev.adjBright = v; ev.invalidate(); });
    addSlider(box, Tx.s(this, "Контраст", "Contrast"), -80, 80, ev.adjContrast, v -> { ev.adjContrast = v; ev.invalidate(); });
    addSlider(box, Tx.s(this, "Насиченість", "Saturation"), -100, 100, ev.adjSat, v -> { ev.adjSat = v; ev.invalidate(); });
    addSlider(box, Tx.s(this, "Теплота", "Warmth"), -100, 100, ev.adjWarm, v -> { ev.adjWarm = v; ev.invalidate(); });
    addSlider(box, Tx.s(this, "Відтінок", "Tint"), -100, 100, ev.adjTint, v -> { ev.adjTint = v; ev.invalidate(); });
    addSlider(box, Tx.s(this, "Віньєтка", "Vignette"), 0, 100, ev.adjVignette, v -> { ev.adjVignette = v; ev.invalidate(); });
    addSlider(box, Tx.s(this, "Матовість", "Fade"), 0, 100, ev.adjFade, v -> { ev.adjFade = v; ev.invalidate(); });
    TextView rst = chipBtn(Tx.s(this, "Скинути корекцію", "Reset adjustments"), false, () -> { ev.resetAdjustments(); selectTab(EditorView.T_ADJUST); });
    box.addView(rst);
    subPanel.addView(box);
  }

  void buildDrawSub(){
    HorizontalScrollView bs = new HorizontalScrollView(this);
    bs.setHorizontalScrollBarEnabled(false);
    LinearLayout rowBrushes = new LinearLayout(this);
    rowBrushes.setGravity(Gravity.CENTER_VERTICAL);
    int[] brushes = {EditorView.B_PEN, EditorView.B_MARKER, EditorView.B_NEON, EditorView.B_DASH, EditorView.B_PIXEL, EditorView.B_ERASER};
    String[] bNames = {
      getString(R.string.brush_pen),
      getString(R.string.brush_marker),
      getString(R.string.brush_neon),
      Tx.s(this, "Пунктир", "Dashed"),
      Tx.s(this, "▦ Пікселі (Цензура)", "▦ Pixelate"),
      getString(R.string.brush_eraser)
    };
    for(int i=0; i<brushes.length; i++){
      final int bIdx = brushes[i];
      rowBrushes.addView(chipBtn(bNames[i], ev.brush == bIdx, () -> { ev.brush = bIdx; selectTab(EditorView.T_DRAW); }));
    }
    bs.addView(rowBrushes);
    subPanel.addView(bs);
    addSlider(subPanel, getString(R.string.thickness), 3, 60, Math.round(ev.brushW), v -> ev.brushW = v);
    subPanel.addView(buildColorRow(true));
  }

  void buildShapeSub(){
    HorizontalScrollView ss = new HorizontalScrollView(this);
    ss.setHorizontalScrollBarEnabled(false);
    LinearLayout r = new LinearLayout(this);
    int[] kinds = {EditorView.S_ARROW, EditorView.S_RECT, EditorView.S_FILLRECT, EditorView.S_CIRCLE, EditorView.S_LINE};
    String[] names = {
      Tx.s(this, "→ Стрілка", "→ Arrow"),
      Tx.s(this, "▢ Рамка", "▢ Box"),
      Tx.s(this, "■ Плашка", "■ Fill Box"),
      Tx.s(this, "○ Коло", "○ Circle"),
      Tx.s(this, "╱ Лінія", "╱ Line")
    };
    for(int i=0; i<kinds.length; i++){
      final int sk = kinds[i];
      r.addView(chipBtn(names[i], ev.shapeKind == sk, () -> { ev.shapeKind = sk; selectTab(EditorView.T_SHAPE); }));
    }
    ss.addView(r);
    subPanel.addView(ss);
    addSlider(subPanel, getString(R.string.thickness), 3, 45, Math.round(ev.brushW), v -> ev.brushW = v);
    subPanel.addView(buildColorRow(false));
  }

  View buildColorRow(boolean withGrad){
    HorizontalScrollView colorScroll = new HorizontalScrollView(this);
    colorScroll.setHorizontalScrollBarEnabled(false);
    LinearLayout rowColors = new LinearLayout(this);
    rowColors.setGravity(Gravity.CENTER_VERTICAL);
    rowColors.setPadding(0, UI.dp(this, 4), 0, 0);

    if(withGrad){
      rowColors.addView(chipBtn("⚡ " + getString(R.string.gradient), ev.grad, () -> { ev.grad = !ev.grad; selectTab(ev.tool); }));
    }

    final TextView[] cViews = new TextView[COLORS.length];
    for(int i=0; i<COLORS.length; i++){
      final int c = COLORS[i];
      TextView d = new TextView(this);
      cViews[i] = d;
      d.setOnClickListener(v -> {
        if(ev.grad){ ev.color2 = ev.color; ev.color = c; } else { ev.color = c; }
        markColors(cViews, ev.color);
        ev.invalidate();
      });
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(UI.dp(this,28), UI.dp(this,28));
      lp.rightMargin = UI.dp(this,6);
      rowColors.addView(d, lp);
    }
    markColors(cViews, ev.color);
    colorScroll.addView(rowColors);
    return colorScroll;
  }

  void markColors(TextView[] sw, int sel){
    for(int i=0; i<sw.length; i++){
      GradientDrawable g = new GradientDrawable();
      g.setShape(GradientDrawable.OVAL);
      g.setColor(COLORS[i]);
      g.setStroke(UI.dp(this, COLORS[i] == sel ? 3 : 1), COLORS[i] == sel ? UI.ACC : 0xFF555555);
      sw[i].setBackground(g);
    }
  }

  void buildTextSub(){
    TextView at = UI.tv(this, "+ " + getString(R.string.add_text), 15, UI.DARKTXT, true);
    at.setGravity(Gravity.CENTER);
    at.setBackground(UI.rr(this, UI.ACC, 20));
    at.setPadding(0, UI.dp(this,10), 0, UI.dp(this,10));
    at.setOnClickListener(v -> textDialog(null));
    subPanel.addView(at);
  }

  void buildStickerSub(){
    HorizontalScrollView hs = new HorizontalScrollView(this);
    hs.setHorizontalScrollBarEnabled(false);
    LinearLayout row = new LinearLayout(this);
    for(final String st : STICKERS){
      TextView tv = UI.tvPlain(this, st, 24, UI.WHITE, false);
      tv.setPadding(UI.dp(this, 8), UI.dp(this, 4), UI.dp(this, 8), UI.dp(this, 4));
      tv.setOnClickListener(v -> ev.addEmojiSticker(st));
      row.addView(tv);
    }
    hs.addView(row);
    subPanel.addView(hs);
  }

  static final int[][] GRADS = {
    {0xFFFF9F43, 0xFFB388FF}, {0xFF3BBDFA, 0xFF3DF0A6}, {0xFFFF5C5C, 0xFFFFD93D}, {0xFF5C7CFA, 0xFFE84393},
    {0xFF2DD4BF, 0xFF5C7CFA}, {0xFF000000, 0xFF5C7CFA}, {0xFFFF6FA5, 0xFFFFD93D}
  };
  void buildGradSub(){
    LinearLayout box = new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL);
    addSlider(box, Tx.s(this, "Прозорість", "Opacity"), 0, 100, ev.ovAlpha, v -> { ev.ovAlpha = v; ev.invalidate(); });
    HorizontalScrollView gs = new HorizontalScrollView(this); gs.setHorizontalScrollBarEnabled(false);
    LinearLayout gr = new LinearLayout(this); gr.setPadding(0, UI.dp(this, 6), 0, 0);
    for(int i = 0; i < GRADS.length; i++){
      final int[] g = GRADS[i];
      TextView sw = UI.tv(this, "", 12, UI.WHITE, true);
      GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{g[0], g[1]}); d.setCornerRadius(UI.dp(this, 14));
      if(ev.ovC1 == g[0] && ev.ovC2 == g[1]) d.setStroke(UI.dp(this, 2), 0xFFFFFFFF);
      sw.setBackground(d);
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(UI.dp(this, 54), UI.dp(this, 34)); lp.rightMargin = UI.dp(this, 8);
      sw.setLayoutParams(lp);
      sw.setOnClickListener(v -> { ev.ovC1 = g[0]; ev.ovC2 = g[1]; if(ev.ovAlpha == 0) ev.ovAlpha = 45; ev.invalidate(); selectTab(EditorView.T_GRAD); });
      gr.addView(sw);
    }
    gs.addView(gr); box.addView(gs);
    HorizontalScrollView ds = new HorizontalScrollView(this); ds.setHorizontalScrollBarEnabled(false);
    LinearLayout dr = new LinearLayout(this); dr.setPadding(0, UI.dp(this, 8), 0, 0);
    String[] dn = {"↘", "↓", "→", "↗"};
    for(int i = 0; i < dn.length; i++){ final int k = i; dr.addView(chipBtn(dn[i], ev.ovDir == k, () -> { ev.ovDir = k; ev.invalidate(); selectTab(EditorView.T_GRAD); })); }
    dr.addView(chipBtn(Tx.s(this, "Вимкнути", "Off"), false, () -> { ev.ovAlpha = 0; ev.invalidate(); selectTab(EditorView.T_GRAD); }));
    ds.addView(dr); box.addView(ds);
    subPanel.addView(box);
  }

  void buildSizeSub(){
    LinearLayout box = new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL);
    box.addView(UI.tv(this, Tx.s(this, "Розмір результату (менше = швидше й легше)", "Output size (smaller = faster and lighter)"), 12.5f, UI.GRAY, false));
    HorizontalScrollView s1 = new HorizontalScrollView(this); s1.setHorizontalScrollBarEnabled(false);
    LinearLayout r1 = new LinearLayout(this); r1.setPadding(0, UI.dp(this, 6), 0, 0);
    int[] pc = {100, 75, 50, 25};
    for(int i = 0; i < pc.length; i++){ final int p = pc[i]; r1.addView(chipBtn(p == 100 ? Tx.s(this, "Оригінал", "Original") : p + "%", outPct == p, () -> { outPct = p; selectTab(EditorView.T_SIZE); })); }
    s1.addView(r1); box.addView(s1);
    box.addView(UI.tv(this, Tx.s(this, "Якість", "Quality"), 12.5f, UI.GRAY, false));
    HorizontalScrollView s2 = new HorizontalScrollView(this); s2.setHorizontalScrollBarEnabled(false);
    LinearLayout r2 = new LinearLayout(this); r2.setPadding(0, UI.dp(this, 6), 0, 0);
    int[] qs = {92, 80, 60};
    String[] qn = {Tx.s(this, "Висока", "High"), Tx.s(this, "Середня", "Medium"), Tx.s(this, "Низька", "Low")};
    for(int i = 0; i < qs.length; i++){ final int q = qs[i]; r2.addView(chipBtn(qn[i], outQ == q, () -> { outQ = q; selectTab(EditorView.T_SIZE); })); }
    s2.addView(r2); box.addView(s2);
    subPanel.addView(box);
  }

  void buildPhotoSub(){
    TextView ap = UI.tv(this, "🖼 " + getString(R.string.add_photo), 15, UI.DARKTXT, true);
    ap.setGravity(Gravity.CENTER);
    ap.setBackground(UI.rr(this, UI.ACC, 20));
    ap.setPadding(0, UI.dp(this,9), 0, UI.dp(this,9));
    ap.setOnClickListener(v -> pickStickerPhoto.launch("image/*"));
    subPanel.addView(ap);

    HorizontalScrollView fs = new HorizontalScrollView(this);
    fs.setHorizontalScrollBarEnabled(false);
    LinearLayout r = new LinearLayout(this);
    r.setPadding(0, UI.dp(this, 6), 0, 0);
    int[] fks = {EditorView.F_NONE, EditorView.F_WHITE, EditorView.F_POLAROID, EditorView.F_CINEMA, EditorView.F_NEON, EditorView.F_CIRCLE};
    String[] fns = {
      Tx.s(this, "Без рамки", "No frame"),
      Tx.s(this, "Біла рамка", "White"),
      Tx.s(this, "Поляроїд", "Polaroid"),
      Tx.s(this, "Кіноплівка", "Cinema"),
      Tx.s(this, "Неонова", "Neon"),
      Tx.s(this, "Кругла маска", "Circle")
    };
    for(int i=0; i<fks.length; i++){
      final int fk = fks[i];
      r.addView(chipBtn(fns[i], ev.frameKind == fk, () -> { ev.frameKind = fk; ev.invalidate(); selectTab(EditorView.T_PHOTO); }));
    }
    fs.addView(r);
    subPanel.addView(fs);
  }

  void onStickerPhotoPicked(Uri u){
    if(u == null) return;
    try {
      InputStream is = getContentResolver().openInputStream(u);
      Bitmap b = BitmapFactory.decodeStream(is);
      if(is != null) is.close();
      if(b != null){
        int max = 1000;
        if(b.getWidth() > max || b.getHeight() > max){
          float scale = Math.min((float)max / b.getWidth(), (float)max / b.getHeight());
          b = Bitmap.createScaledBitmap(b, Math.round(b.getWidth()*scale), Math.round(b.getHeight()*scale), true);
        }
        ev.addSticker(b);
      }
    } catch(Exception e){}
  }

  void stickerActions(final EditorView.Sticker s){
    String[] o = {getString(R.string.to_front), getString(R.string.delete)};
    new AlertDialog.Builder(this)
      .setItems(Icons.items(this, o), (d, i) -> {
        if(i == 0) ev.toFront(s);
        else ev.remove(s);
      }).show();
  }

  void buildFilterSub(){
    HorizontalScrollView scroll = new HorizontalScrollView(this);
    scroll.setHorizontalScrollBarEnabled(false);
    LinearLayout row = new LinearLayout(this);
    row.setGravity(Gravity.CENTER_VERTICAL);

    String[] fNames = {
      getString(R.string.filter_none),
      Tx.s(this, "Яскравий", "Vivid"),
      getString(R.string.filter_bw),
      Tx.s(this, "Нуар", "Noir"),
      getString(R.string.filter_warm),
      getString(R.string.filter_cool),
      getString(R.string.filter_vintage),
      Tx.s(this, "Сепія", "Sepia"),
      Tx.s(this, "Кіно", "Cinema"),
      Tx.s(this, "Кіберпанк", "Cyber"),
      Tx.s(this, "Захід", "Sunset"),
      Tx.s(this, "Пастель", "Pastel"),
      Tx.s(this, "Драма", "Drama"),
      Tx.s(this, "Ретро 80s", "Retro 80s"),
      Tx.s(this, "Поляроїд", "Polaroid"),
      Tx.s(this, "Негатив", "Invert")
    };

    for(int i=0; i<fNames.length; i++){
      final int idx = i;
      row.addView(chipBtn(fNames[i], curFilterIdx == idx, () -> { curFilterIdx = idx; applyFilter(idx); selectTab(EditorView.T_FILTER); }));
    }
    scroll.addView(row);
    subPanel.addView(scroll);
  }

  void applyFilter(int f){
    ColorMatrix cm = null;
    switch(f){
      case 1: cm = new ColorMatrix(); cm.setSaturation(1.45f); break;
      case 2: cm = new ColorMatrix(); cm.setSaturation(0f); break;
      case 3: cm = new ColorMatrix(); cm.setSaturation(0f);
        cm.postConcat(new ColorMatrix(new float[]{1.4f,0,0,0,-40, 0,1.4f,0,0,-40, 0,0,1.4f,0,-40, 0,0,0,1,0})); break;
      case 4: cm = new ColorMatrix(new float[]{1.15f,0,0,0,12, 0,1.05f,0,0,5, 0,0,0.88f,0,0, 0,0,0,1,0}); break;
      case 5: cm = new ColorMatrix(new float[]{0.88f,0,0,0,0, 0,1.02f,0,0,5, 0,0,1.22f,0,16, 0,0,0,1,0}); break;
      case 6: cm = new ColorMatrix(new float[]{1.05f,0.06f,0.05f,0,20, 0.05f,0.95f,0.05f,0,10, 0.05f,0.05f,0.80f,0,-10, 0,0,0,1,0}); break;
      case 7: cm = new ColorMatrix(new float[]{0.393f,0.769f,0.189f,0,0, 0.349f,0.686f,0.168f,0,0, 0.272f,0.534f,0.131f,0,0, 0,0,0,1,0}); break;
      case 8: cm = new ColorMatrix(new float[]{1.18f,0,0,0,6, 0,1.05f,0.05f,0,0, 0,0.08f,1.12f,0,-8, 0,0,0,1,0}); break;
      case 9: cm = new ColorMatrix(new float[]{1.25f,0,0.2f,0,0, 0,0.95f,0.15f,0,0, 0.2f,0,1.35f,0,14, 0,0,0,1,0}); break;
      case 10: cm = new ColorMatrix(new float[]{1.25f,0.08f,0,0,18, 0.05f,1.02f,0,0,4, 0,0,0.82f,0,-12, 0,0,0,1,0}); break;
      case 11: cm = new ColorMatrix(); cm.setSaturation(0.75f);
        cm.postConcat(new ColorMatrix(new float[]{0.92f,0,0,0,22, 0,0.92f,0,0,22, 0,0,0.94f,0,24, 0,0,0,1,0})); break;
      case 12: cm = new ColorMatrix(); cm.setSaturation(0.8f);
        cm.postConcat(new ColorMatrix(new float[]{1.32f,0,0,0,-32, 0,1.32f,0,0,-32, 0,0,1.32f,0,-32, 0,0,0,1,0})); break;
      case 13: cm = new ColorMatrix(new float[]{1.1f,0.1f,0,0,10, 0,1.0f,0.12f,0,8, 0.12f,0,1.15f,0,18, 0,0,0,1,0}); break;
      case 14: cm = new ColorMatrix(new float[]{1.08f,0.04f,0,0,14, 0,1.06f,0.03f,0,10, 0,0.03f,0.96f,0,6, 0,0,0,1,0}); break;
      case 15: cm = new ColorMatrix(new float[]{-1,0,0,0,255, 0,-1,0,0,255, 0,0,-1,0,255, 0,0,0,1,0}); break;
    }
    ev.setFilter(cm);
  }

  Bitmap load(String path){
    if(path == null) return null;
    BitmapFactory.Options o = new BitmapFactory.Options();
    o.inJustDecodeBounds = true;
    BitmapFactory.decodeFile(path, o);
    int ss = 1;
    while(Math.max(o.outWidth, o.outHeight) / ss > 2000) ss *= 2;
    BitmapFactory.Options o2 = new BitmapFactory.Options();
    o2.inSampleSize = ss;
    return BitmapFactory.decodeFile(path, o2);
  }

  void done(){
    try {
      Bitmap r = ev.render();
      if(outPct < 100){ int nw = Math.max(1, Math.round(r.getWidth() * outPct / 100f)), nh = Math.max(1, Math.round(r.getHeight() * outPct / 100f)); r = Bitmap.createScaledBitmap(r, nw, nh, true); }
      FileOutputStream f = new FileOutputStream(outPath);
      r.compress(Bitmap.CompressFormat.JPEG, outQ, f);
      f.close();
      setResult(RESULT_OK, new Intent().putExtra("out", outPath));
      finish();
    } catch(Exception e){
      setResult(RESULT_CANCELED);
      finish();
    }
  }

  void textActions(final EditorView.TextItem t){
    String[] o = {getString(R.string.edit), getString(R.string.delete)};
    new AlertDialog.Builder(this)
      .setItems(Icons.items(this, o), (d, i) -> {
        if(i == 0) textDialog(t);
        else ev.remove(t);
      }).show();
  }

  void textDialog(final EditorView.TextItem ex){
    LinearLayout box = new LinearLayout(this);
    box.setOrientation(LinearLayout.VERTICAL);
    int p = UI.dp(this, 18);
    box.setPadding(p, p, p, p);

    final EditText et = new IncogEdit(this);
    et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
    if(ex != null) et.setText(ex.s);
    box.addView(et);

    final int[] bgSt = {ex != null ? ex.bgStyle : 1};
    final int[] fontIdx = {ex != null ? ex.fontIdx : 0};
    final LinearLayout stRow = new LinearLayout(this);
    stRow.setPadding(0, UI.dp(this, 8), 0, UI.dp(this, 4));
    String[] stNames = {Tx.s(this,"Контур","Outline"), Tx.s(this,"Плашка","Dark"), Tx.s(this,"Колір","Fill"), Tx.s(this,"Неон","Neon")};
    final TextView[] stBtns = new TextView[4];
    for(int i=0; i<4; i++){
      final int idx = i;
      TextView b = UI.tv(this, stNames[i], 12, i==bgSt[0]?UI.ACC:UI.WHITE, true);
      b.setPadding(UI.dp(this,8), UI.dp(this,5), UI.dp(this,8), UI.dp(this,5));
      b.setBackground(i==bgSt[0]?UI.rr(this,UI.ACCD,10):UI.ring(this,0xFF444444,10,1));
      b.setOnClickListener(v -> {
        bgSt[0] = idx;
        for(int j=0;j<4;j++){ stBtns[j].setTextColor(j==idx?UI.ACC:UI.WHITE); stBtns[j].setBackground(j==idx?UI.rr(this,UI.ACCD,10):UI.ring(this,0xFF444444,10,1)); }
      });
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2,-2); lp.rightMargin = UI.dp(this,5);
      stRow.addView(b, lp); stBtns[i] = b;
    }
    box.addView(stRow);

    final LinearLayout fnRow = new LinearLayout(this);
    fnRow.setPadding(0, UI.dp(this, 4), 0, UI.dp(this, 6));
    String[] fnNames = {"Sans", "Serif", "Mono", "Script"};
    final TextView[] fnBtns = new TextView[4];
    for(int i=0; i<4; i++){
      final int idx = i;
      TextView b = UI.tv(this, fnNames[i], 12, i==fontIdx[0]?UI.ACC:UI.WHITE, true);
      b.setPadding(UI.dp(this,8), UI.dp(this,5), UI.dp(this,8), UI.dp(this,5));
      b.setBackground(i==fontIdx[0]?UI.rr(this,UI.ACCD,10):UI.ring(this,0xFF444444,10,1));
      b.setOnClickListener(v -> {
        fontIdx[0] = idx;
        for(int j=0;j<4;j++){ fnBtns[j].setTextColor(j==idx?UI.ACC:UI.WHITE); fnBtns[j].setBackground(j==idx?UI.rr(this,UI.ACCD,10):UI.ring(this,0xFF444444,10,1)); }
      });
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2,-2); lp.rightMargin = UI.dp(this,5);
      fnRow.addView(b, lp); fnBtns[i] = b;
    }
    box.addView(fnRow);

    final int[] col = {ex != null ? ex.color : COLORS[0]};
    HorizontalScrollView cs = new HorizontalScrollView(this);
    final LinearLayout row = new LinearLayout(this);
    row.setPadding(0, UI.dp(this, 6), 0, UI.dp(this, 6));
    final TextView[] sw = new TextView[COLORS.length];
    for(int i=0; i<COLORS.length; i++){
      final int c = COLORS[i];
      TextView d = new TextView(this);
      sw[i] = d;
      d.setOnClickListener(v -> { col[0] = c; markColors(sw, col[0]); });
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(UI.dp(this, 26), UI.dp(this, 26));
      lp.rightMargin = UI.dp(this, 6);
      row.addView(d, lp);
    }
    markColors(sw, col[0]);
    cs.addView(row);
    box.addView(cs);

    box.addView(UI.tv(this, getString(R.string.font_size), 14, UI.GRAY, false));
    final SeekBar sb = new SeekBar(this);
    sb.setMax(22);
    sb.setProgress(ex != null ? Math.max(0, Math.round(ex.size / bmp.getWidth() * 100f) - 3) : 5);
    box.addView(sb);

    new AlertDialog.Builder(this)
      .setTitle(R.string.add_text)
      .setView(box)
      .setPositiveButton("OK", (d, w) -> {
        String s = et.getText().toString().trim();
        if(s.isEmpty()) return;
        float size = bmp.getWidth() * (sb.getProgress() + 3) / 100f;
        if(ex != null){
          ex.s = s; ex.color = col[0]; ex.size = size; ex.bgStyle = bgSt[0]; ex.fontIdx = fontIdx[0];
          ev.invalidate();
        } else {
          ev.addText(s, col[0], size, bgSt[0], fontIdx[0]);
        }
      })
      .setNegativeButton(R.string.cancel, null)
      .show();
  }
}
