package online.evectum.ebook;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import java.time.*;
import java.util.*;
import java.util.function.Supplier;
import org.json.*;
import org.jsoup.Jsoup;
import org.jsoup.nodes.*;

/** Maps Rust's semantic layout and action identifiers to Android widgets. */
final class NativePage {
  final Main m;
  final LinearLayout root;
  final Map<String, Supplier<String>> fields = new LinkedHashMap<>();
  final Map<String, Runnable> clear = new HashMap<>();
  final Typeface script;
  ScrollView scroll;
  boolean inSettings;
  boolean night;
  int ink, muted, paper, surface, wash, accent, line;

  NativePage(Main activity) {
    m = activity;
    root = column();
    root.setForceDarkAllowed(false);
    script = Typeface.createFromAsset(m.getAssets(), "script.ttf");
    root.setOnApplyWindowInsetsListener(
        (v, insets) -> {
          android.graphics.Insets a =
              insets.getInsets(
                  WindowInsets.Type.systemBars()
                      | WindowInsets.Type.displayCutout()
                      | WindowInsets.Type.ime());
          v.setPadding(a.left, a.top, a.right, a.bottom);
          return insets;
        });
  }

  int dp(float x) {
    return Math.round(m.getResources().getDisplayMetrics().density * x);
  }

  int color(String s) {
    return Color.parseColor(s);
  }

  LinearLayout column() {
    LinearLayout p = new LinearLayout(m);
    p.setOrientation(LinearLayout.VERTICAL);
    return p;
  }

  LinearLayout row() {
    LinearLayout p = new LinearLayout(m);
    p.setGravity(Gravity.CENTER_VERTICAL);
    return p;
  }

  void pad(View v, int x, int y) {
    v.setPadding(dp(x), dp(y), dp(x), dp(y));
  }

  GradientDrawable bg(int fill, int radius, boolean outline) {
    GradientDrawable d = new GradientDrawable();
    d.setColor(fill);
    d.setCornerRadius(dp(radius));
    if (outline) d.setStroke(dp(1), line);
    return d;
  }

  void add(LinearLayout p, View v) {
    boolean horizontal = p.getOrientation() == LinearLayout.HORIZONTAL;
    p.addView(v, new LinearLayout.LayoutParams(horizontal ? 0 : -1, -2, horizontal ? 1 : 0));
  }

  TextView text(String s, float size, int color) {
    TextView t = new TextView(m);
    t.setText(s);
    t.setTextSize(size);
    t.setTextColor(color);
    return t;
  }

  void divider(LinearLayout p) {
    View v = new View(m);
    v.setBackgroundColor(line);
    p.addView(v, new LinearLayout.LayoutParams(-1, dp(1)));
  }

  void activate(View v, Runnable action) {
    v.setFocusable(true);
    v.setOnClickListener(x -> action.run());
  }

  JSONObject form() {
    JSONObject values = new JSONObject();
    try {
      for (Map.Entry<String, Supplier<String>> f : fields.entrySet())
        values.put(f.getKey(), f.getValue().get());
    } catch (JSONException e) {
      throw new IllegalStateException(e);
    }
    return values;
  }

  void send(Element e) {
    String op = e.attr("data-op");
    if (op.isEmpty()) {
      if (e.attr("data-local").equals("clear-date")) {
        for (Runnable r : clear.values()) r.run();
        return;
      }
      Element f = e.closest("form");
      if (f != null) m.action(f.attr("data-send"), form());
      return;
    }
    JSONObject args = new JSONObject();
    try {
      for (Attribute a : e.attributes())
        if (a.getKey().startsWith("data-") && !a.getKey().equals("data-op"))
          args.put(a.getKey().substring(5), a.getValue());
    } catch (JSONException ex) {
      throw new IllegalStateException(ex);
    }
    m.action(op, args);
  }

  ImageView logo(boolean full) {
    ImageView image = new ImageView(m);
    image.setScaleType(ImageView.ScaleType.FIT_CENTER);
    image.setAdjustViewBounds(true);
    image.setContentDescription("EVECTUM");
    int id =
        full
            ? (night ? R.drawable.signature_dark : R.drawable.signature_light)
            : (night ? R.drawable.master_dark : R.drawable.master_light);
    image.setImageResource(id);
    activate(
        image,
        () -> m.external(new Intent(Intent.ACTION_VIEW, Uri.parse("https://evectum.online/"))));
    return image;
  }

  void render(String html, boolean dark) {
    int oldOffset = inSettings && scroll != null ? scroll.getScrollY() : 0;
    night = dark;
    ink = color(dark ? "#F3F2E8" : "#232922");
    muted = color(dark ? "#B9C0AE" : "#596453");
    paper = color(dark ? "#191C19" : "#F6F5EF");
    surface = color(dark ? "#242923" : "#FFFDF7");
    wash = color(dark ? "#344033" : "#E6EBDF");
    accent = color(dark ? "#CAD5B4" : "#41563D");
    line = color(dark ? "#3E463B" : "#D9DED2");
    fields.clear();
    clear.clear();
    root.removeAllViews();
    root.setBackgroundColor(paper);
    Document doc = Jsoup.parse(html);
    inSettings = doc.selectFirst("section.settings") != null;
    LinearLayout header = row();
    if (inSettings) { ImageView back=icon("back",ink); back.setContentDescription(ebookBack(doc)); pad(back,9,9); activate(back, () -> m.action("home",new JSONObject())); header.addView(back,new LinearLayout.LayoutParams(dp(48),dp(48))); }
    pad(header, 20, 3);
    TextView name = text("E-Book", 25, ink);
    name.setTypeface(Typeface.SERIF, Typeface.ITALIC);
    name.setMinHeight(dp(48));
    name.setGravity(Gravity.CENTER_VERTICAL);
    activate(name, () -> m.action("home", new JSONObject()));
    add(header, name);
    header.addView(logo(false), new LinearLayout.LayoutParams(dp(104), dp(46)));
    root.addView(header);
    divider(root);
    scroll = new ScrollView(m);
    scroll.setVerticalScrollBarEnabled(false);
    LinearLayout content = column();
    content.setFocusableInTouchMode(true);
    pad(content, 18, 14);
    scroll.addView(content);
    root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
    Element main = doc.selectFirst("main");
    if (main != null) for (Element e : main.children()) node(content, e);
    Element nav = doc.selectFirst("nav");
    if(inSettings && oldOffset > 0) { ScrollView current=scroll; current.post(() -> current.scrollTo(0,oldOffset)); }
    if (nav != null && !inSettings) {
      divider(root);
      LinearLayout bar = row();
      pad(bar, 5, 6);
      for (Element e : nav.children()) {
        String op = e.attr("data-op");
        ImageView b=icon(op,e.hasClass("mic")?paper:ink);
        pad(b,12,12);
        b.setContentDescription(e.hasAttr("aria-label")?e.attr("aria-label"):e.text());
        if (op.equals("mic")) b.setBackground(bg(accent,18,false));
        activate(b, () -> send(e));
        bar.addView(b,new LinearLayout.LayoutParams(0,dp(48),1));
      }
      root.addView(bar);
    }
  }

  String ebookBack(Document doc) {
    return doc.selectFirst("section.settings").attr("data-back");
  }

  ImageView icon(String name,int tint) {
    int id;
    switch(name) {
      case "all": id=R.drawable.ic_list;break;
      case "settings": id=R.drawable.ic_settings;break;
      case "edit": id=R.drawable.ic_add;break;
      case "capture": id=R.drawable.ic_write;break;
      case "mic": id=R.drawable.microphone;break;
      case "back": id=R.drawable.ic_back;break;
      case "time": id=R.drawable.ic_time;break;
      case "play": id=R.drawable.ic_play;break;
      default: id=R.drawable.ic_next;
    }
    ImageView v=new ImageView(m);
    v.setImageResource(id);
    v.setColorFilter(tint);
    v.setScaleType(ImageView.ScaleType.FIT_CENTER);
    return v;
  }

  void node(LinearLayout p, Element e) {
    String tag = e.tagName();
    if (e.hasClass("settings")) { new SettingsPage(this).render(p,e); return; }
    if (e.hasClass("grid")) {
      calendar(p, e);
      return;
    }
    if (e.hasClass("task")) {
      task(p, e);
      return;
    }
    if (e.hasClass("actions")) {
      LinearLayout wrap = column();
      LinearLayout r = null;
      int i = 0;
      for (Element a : e.children()) {
        if (i++ % 3 == 0) {
          r = row();
          wrap.addView(r);
        }
        node(r, a);
      }
      add(p, wrap);
      return;
    }
    if (tag.equals("label")) {
      input(p, e);
      return;
    }
    if (tag.equals("details")) {
      Element summary = e.selectFirst("summary");
      TextView ask = buttonText(summary.text(), false);
      activate(
          ask,
          () ->
              new AlertDialog.Builder(m.dialogContext())
                  .setTitle(summary.text())
                  .setNegativeButton(android.R.string.cancel, null)
                  .setPositiveButton(android.R.string.ok, (d, w) -> send(e.selectFirst("button")))
                  .show());
      add(p, ask);
      return;
    }
    if (tag.equals("button")) {
      TextView t = buttonText(e.text(), e.hasClass("primary") || e.hasClass("mic"));
      if (e.hasClass("soft")) t.setBackground(bg(wash, 13, false));
      if (e.attr("data-op").equals("mic")) {
        t.setText("");
        android.graphics.drawable.Drawable icon = m.getDrawable(R.drawable.microphone);
        icon.setTint(paper);
        icon.setBounds(0, 0, dp(24), dp(24));
        t.setCompoundDrawables(null, icon, null, null);
        pad(t, 3, 8);
      }
      if (!e.attr("aria-label").isEmpty()) t.setContentDescription(e.attr("aria-label"));
      if (e.attr("data-op").equals("filter")
          && e.hasAttr("data-color")
          && !e.attr("data-color").isEmpty()) {
        t.setText("●");
        t.setTextSize(22);
        t.setTextColor(color(e.selectFirst("i").attr("style").split(":")[1]));
      }
      activate(t, () -> send(e));
      add(p, t);
      return;
    }
    if (tag.equals("a")) {
      if (e.hasClass("signature")) {
        ImageView image = logo(true);
        p.addView(image, new LinearLayout.LayoutParams(dp(242), dp(68)));
        return;
      }
      TextView a = buttonText(e.text(), false);
      activate(
          a,
          () -> m.external(new Intent(Intent.ACTION_VIEW, Uri.parse("https://evectum.online/"))));
      add(p, a);
      return;
    }
    if (tag.matches("h[123]|legend|p|dt|dd|span")) {
      if (!e.children().isEmpty() && e.text().contains("evectum.online")) {
        for (Element c : e.children()) node(p, c);
        return;
      }
      boolean heading = tag.startsWith("h") || tag.equals("legend");
      TextView t =
          text(e.text(), heading ? (tag.equals("h1") ? 30 : 22) : 16, heading ? ink : muted);
      if (heading) t.setTypeface(Typeface.SERIF);
      if (e.parent() != null && e.parent().hasClass("month") && tag.equals("h1")) {
        t.setTypeface(script);
        t.setTextSize(31);
        t.setGravity(Gravity.CENTER);
      }
      t.setAccessibilityHeading(heading);
      pad(t, 0, heading ? 7 : 3);
      add(p, t);
      return;
    }
    boolean horizontal = e.hasClass("row") || e.hasClass("month") || e.hasClass("today");
    LinearLayout inner = horizontal ? row() : column();
    if (e.hasClass("section")) pad(inner, 0, 12);
    if (e.hasClass("month")) {
      for (Element c : e.children()) {
        if (c.tagName().equals("button")) {
          TextView b = buttonText(c.text(), false);
          activate(b, () -> send(c));
          inner.addView(b, new LinearLayout.LayoutParams(dp(42), dp(46)));
        } else node(inner, c);
      }
    } else for (Element c : e.children()) node(inner, c);
    add(p, inner);
  }

  TextView buttonText(String label, boolean primary) {
    TextView t = text(label, 15, primary ? paper : ink);
    t.setGravity(Gravity.CENTER);
    pad(t, 5, 6);
    t.setMinHeight(dp(44));
    if (primary) t.setBackground(bg(accent, 22, false));
    return t;
  }

  void calendar(LinearLayout p, Element grid) {
    LinearLayout stack = column(), r = null;
    int i = 0;
    for (Element e : grid.children()) {
      if (i++ % 7 == 0) {
        r = row();
        stack.addView(r);
      }
      boolean day = e.tagName().equals("button");
      TextView t = text(e.text(), day ? 19 : 11, day ? ink : muted);
      t.setGravity(Gravity.CENTER);
      t.setMinHeight(dp(day ? 40 : 28));
      if (day) {
        t.setTypeface(Typeface.SERIF);
        if (e.hasClass("selected") || e.hasClass("todaymark"))
          t.setBackground(bg(wash, 22, e.hasClass("selected")));
        if (e.hasClass("marked")) t.setTypeface(Typeface.SERIF, Typeface.BOLD);
        t.setContentDescription(e.attr("aria-label"));
        activate(t, () -> send(e));
      }
      add(r, t);
    }
    while (i++ % 7 != 0) add(r, new View(m));
    add(p, stack);
  }

  void task(LinearLayout p, Element e) {
    LinearLayout r = row();
    Element toggle = e.child(0), edit = e.child(1);
    TextView mark = buttonText(toggle.text(), false);
    mark.setContentDescription(toggle.attr("aria-label"));
    activate(mark, () -> send(toggle));
    r.addView(mark, new LinearLayout.LayoutParams(dp(44), dp(48)));
    LinearLayout info = column();
    pad(info, 4, 7);
    TextView title = text(edit.selectFirst("strong").text(), 18, ink);
    if (e.hasClass("done"))
      title.setPaintFlags(title.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
    Element swatch = edit.selectFirst(".swatch");
    View stripe = new View(m);
    stripe.setBackgroundColor(color(swatch.attr("style").split(":")[1]));
    r.addView(stripe, new LinearLayout.LayoutParams(dp(3), dp(22)));
    info.addView(title);
    info.addView(text(edit.selectFirst("small").text(), 13, muted));
    activate(info, () -> send(edit));
    add(r, info);
    add(p, r);
    divider(p);
  }

  void input(LinearLayout p, Element label) {
    Element e = label.selectFirst("input,textarea,select");
    if (e == null) return;
    String key = e.attr("name"), type = e.attr("type"), caption = label.ownText();
    LinearLayout box = column();
    pad(box, 3, 4);
    add(p, box);
    if (type.equals("checkbox")) {
      CheckBox check = new CheckBox(m);
      check.setText(caption);
      check.setTextColor(ink);
      check.setChecked(e.hasAttr("checked"));
      fields.put(key, () -> check.isChecked() ? "on" : "");
      box.addView(check);
      return;
    }
    box.addView(text(caption, 13, muted));
    String initial = e.attr("value");
    if (e.tagName().equals("select")) {
      List<Element> opts = e.select("option");
      String[] labels = new String[opts.size()];
      int[] ix = {0};
      for (int i = 0; i < opts.size(); i++) {
        labels[i] = opts.get(i).text();
        if (opts.get(i).hasAttr("selected")) ix[0] = i;
      }
      TextView pick = buttonText(labels[ix[0]], false);
      pick.setBackground(bg(surface, 10, true));
      pick.setContentDescription(caption);
      activate(
          pick,
          () ->
              new AlertDialog.Builder(m.dialogContext())
                  .setTitle(caption)
                  .setSingleChoiceItems(
                      labels,
                      ix[0],
                      (d, w) -> {
                        ix[0] = w;
                        pick.setText(labels[w]);
                        d.dismiss();
                      })
                  .show());
      box.addView(pick);
      fields.put(key, () -> opts.get(ix[0]).attr("value"));
      return;
    }
    if (type.equals("date") || type.equals("time")) {
      String[] value = {initial};
      TextView pick = buttonText(initial.isEmpty() ? "—" : initial, false);
      pick.setContentDescription(caption);
      pick.setBackground(bg(surface, 10, true));
      box.addView(pick);
      fields.put(key, () -> value[0]);
      clear.put(
          key,
          () -> {
            value[0] = "";
            pick.setText("—");
          });
      activate(
          pick,
          () -> {
            if (type.equals("date")) {
              LocalDate d = value[0].isEmpty() ? LocalDate.now() : LocalDate.parse(value[0]);
              new DatePickerDialog(
                      m.dialogContext(),
                      (v, y, mm, dd) -> {
                        value[0] = LocalDate.of(y, mm + 1, dd).toString();
                        pick.setText(value[0]);
                      },
                      d.getYear(),
                      d.getMonthValue() - 1,
                      d.getDayOfMonth())
                  .show();
            } else {
              LocalTime t = value[0].isEmpty() ? LocalTime.now() : LocalTime.parse(value[0]);
              new TimePickerDialog(
                      m.dialogContext(),
                      (v, h, mm) -> {
                        value[0] = String.format(Locale.ROOT, "%02d:%02d", h, mm);
                        pick.setText(value[0]);
                      },
                      t.getHour(),
                      t.getMinute(),
                      true)
                  .show();
            }
          });
      return;
    }
    EditText edit = new EditText(m);
    edit.setTextColor(ink);
    edit.setHintTextColor(muted);
    edit.setBackground(bg(surface, 10, true));
    pad(edit, 10, 9);
    edit.setContentDescription(caption);
    if (type.equals("number")) edit.setInputType(InputType.TYPE_CLASS_NUMBER);
    else if (e.tagName().equals("textarea")) {
      edit.setMinLines(2);
      edit.setGravity(Gravity.TOP);
      edit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
    } else edit.setSingleLine();
    edit.setHint(e.attr("placeholder"));
    edit.setText(e.tagName().equals("textarea") ? e.wholeText() : initial);
    box.addView(edit);
    fields.put(key, () -> edit.getText().toString());
  }
}
