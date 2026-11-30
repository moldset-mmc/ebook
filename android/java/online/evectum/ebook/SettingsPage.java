package online.evectum.ebook;

import android.app.*;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.view.*;
import android.widget.*;
import java.time.LocalTime;
import java.util.Locale;
import org.json.*;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

/** A single scrolling preferences page. Every control commits its own change. */
final class SettingsPage {
  final NativePage page;
  final Main main;

  SettingsPage(NativePage page) { this.page = page; main = page.m; }

  void render(LinearLayout target, Element section) {
    TextView title = page.text(section.selectFirst("h1").text(), 34, page.ink);
    title.setTypeface(Typeface.SERIF);
    title.setAccessibilityHeading(true);
    page.pad(title, 0, 4);
    target.addView(title);
    LinearLayout group = null;
    for (Element item : section.selectFirst("form").children()) {
      if (item.tagName().equals("h2")) {
        TextView heading = page.text(item.text(), 21, page.ink);
        heading.setTypeface(Typeface.SERIF);
        heading.setAccessibilityHeading(true);
        heading.setPadding(0,page.dp(23),0,page.dp(8));
        target.addView(heading);
        group = page.column();
        group.setBackground(page.bg(page.surface,14,false));
        page.pad(group,14,2);
        target.addView(group);
        continue;
      }
      if (group == null) continue;
      if (group.getChildCount() > 0) page.divider(group);
      if (item.tagName().equals("button")) {
        String op = item.attr("data-op");
        String value = op.equals("picktone") ? main.toneTitle(item.attr("data-default")) : "";
        View row = link(group,item.text(),value,op.equals("listen") ? "play" : "next");
        page.activate(row, () -> page.send(item));
        continue;
      }
      Element control = item.selectFirst("input,select");
      String key = control.attr("name"), label = item.ownText();
      if (key.equals("theme")) {
        theme(group, control);
      } else if (control.tagName().equals("select")) {
        Elements opts = control.select("option");
        int selected = 0;
        String[] names = new String[opts.size()];
        for (int i=0;i<opts.size();i++) {
          names[i]=opts.get(i).text();
          if (opts.get(i).hasAttr("selected")) selected=i;
        }
        final int current=selected;
        View row=link(group,label,names[current],"next");
        page.activate(row, () -> new AlertDialog.Builder(main.dialogContext())
            .setTitle(label).setSingleChoiceItems(names,current,(dialog,index) -> {
              dialog.dismiss(); main.setPreference(key,opts.get(index).val());
            }).show());
      } else if (control.attr("type").equals("checkbox")) {
        Switch toggle = new Switch(main);
        toggle.setText(label);
        toggle.setTextSize(15);
        toggle.setTextColor(page.ink);
        toggle.setSwitchPadding(page.dp(12));
        toggle.setMinHeight(page.dp(54));
        int[][] states = {{android.R.attr.state_checked}, {}};
        toggle.setTrackTintList(new ColorStateList(states,new int[]{page.accent,page.muted}));
        toggle.setThumbTintList(new ColorStateList(states,new int[]{page.paper,page.surface}));
        toggle.setChecked(control.hasAttr("checked"));
        toggle.setOnCheckedChangeListener((v,checked) -> main.setPreference(key,checked ? "on":""));
        group.addView(toggle);
      } else {
        String value=control.val();
        View row=link(group,label,value,"time");
        page.activate(row, () -> {
          LocalTime time=LocalTime.parse(value);
          new TimePickerDialog(main.dialogContext(), (picker,h,m) ->
              main.setPreference(key,String.format(Locale.ROOT,"%02d:%02d",h,m)),
              time.getHour(),time.getMinute(),true).show();
        });
      }
    }
  }

  void theme(LinearLayout group, Element control) {
    LinearLayout strip=page.row();
    page.pad(strip,0,7);
    for (Element option: control.select("option")) {
      boolean selected=option.hasAttr("selected");
      TextView b=page.text(option.text(),14,selected?page.paper:page.ink);
      b.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
      b.setGravity(Gravity.CENTER);
      b.setMinHeight(page.dp(48));
      page.pad(b,3,4);
      b.setSelected(selected);
      b.setBackground(page.bg(selected?page.accent:page.surface,10,false));
      page.activate(b, () -> main.setPreference("theme",option.val()));
      page.add(strip,b);
    }
    group.addView(strip);
  }

  View link(LinearLayout group,String title,String value,String glyph) {
    LinearLayout r=page.row();
    r.setMinimumHeight(page.dp(52));
    TextView label=page.text(title,15,page.ink);
    r.addView(label,new LinearLayout.LayoutParams(0,-2,value.isEmpty()?1:1.22f));
    if (!value.isEmpty()) {
      TextView detail=page.text(value,14,page.muted);
      detail.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
      r.addView(detail,new LinearLayout.LayoutParams(0,-2,1));
    }
    ImageView icon=page.icon(glyph,page.muted);
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(page.dp(17),page.dp(17));
    lp.leftMargin=page.dp(7);
    r.addView(icon,lp);
    r.setContentDescription(value.isEmpty()?title:title+", "+value);
    group.addView(r);
    return r;
  }
}
