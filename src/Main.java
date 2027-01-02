// 安卓主界面 · 切换已配对设备，支持一键选图和发送剪贴板内容
package app.litedrop;

import android.app.*;
import org.json.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.*;
import android.provider.*;
import android.text.InputType;
import android.view.*;
import android.webkit.MimeTypeMap;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

public class Main extends Activity {
    static final int INK=0xff18191c, MUTED=0xff676d75, WHITE=0xffffffff;
    SharedPreferences prefs;
    LinearLayout panel,nearby;
    TextView state,detail,progress,manual,refresh,shared,cancel;
    ProgressBar bar;
    final ArrayList<Uri> pending=new ArrayList<>();
    final ArrayList<String> pendingIds=new ArrayList<>();
    volatile boolean modern;
    final Object reconnect=new Object();
    byte[] textBytes;
    void resetPending(){textBytes=null;pendingIds.clear();pending.clear();}
    final AtomicInteger generation=new AtomicInteger();
    volatile Link down,up;
    volatile boolean visible,connected,sending,receiving;
    final ExecutorService listener=Executors.newSingleThreadExecutor(),uploader=Executors.newSingleThreadExecutor();
    final Handler ui=new Handler(Looper.getMainLooper());
    int dp(int x){return Math.round(x*getResources().getDisplayMetrics().density);}
    GradientDrawable bg(int color,int radius){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;
    }
    TextView text(LinearLayout parent,String s,int size,int color,boolean bold,int gap){
        TextView v=new TextView(this);v.setText(s);v.setTextSize(size);v.setTextColor(color);
        if(bold)v.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(gap);
        parent.addView(v,p);return v;
    }
    TextView btn(LinearLayout parent,String title,boolean primary,View.OnClickListener click){
        TextView v=text(parent,title,16,primary?WHITE:INK,true,12);
        v.setGravity(Gravity.CENTER);v.setPadding(dp(12),dp(16),dp(12),dp(16));
        v.setBackground(bg(primary?INK:0xfff3f4f5,12));v.setOnClickListener(click);v.setFocusable(true);
        android.util.TypedValue t=new android.util.TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground,t,true);v.setForeground(getDrawable(t.resourceId));
        return v;
    }
    LinearLayout column(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    LinearLayout history,rows,controls;
    TextView clearHistory,historyTitle;
    FrameLayout page;
    View bodyView;
    int filter=0;
    final ArrayList<JSONObject> entries=new ArrayList<>();
    final ExecutorService images=Executors.newSingleThreadExecutor();
    final android.util.LruCache<String,Bitmap> thumbs=new android.util.LruCache<>(32);
    LinearLayout row(){
        LinearLayout l=new LinearLayout(this);l.setGravity(Gravity.CENTER_VERTICAL);return l;
    }
    void space(View v,int top,int left){
        LinearLayout.LayoutParams p=(LinearLayout.LayoutParams)v.getLayoutParams();
        p.topMargin=dp(top);p.leftMargin=dp(left);v.setLayoutParams(p);
    }
    void weight(View v,float w){v.setLayoutParams(new LinearLayout.LayoutParams(0,-2,w));}
    void tap(View v,View.OnClickListener f){
        v.setOnClickListener(f);v.setFocusable(true);v.setMinimumHeight(dp(44));
        android.util.TypedValue t=new android.util.TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground,t,true);
        v.setForeground(getDrawable(t.resourceId));
    }
    TextView action(LinearLayout p,String title,View.OnClickListener f){
        TextView v=text(p,title,14,INK,false,0);v.setGravity(Gravity.CENTER);
        v.setLayoutParams(new LinearLayout.LayoutParams(-2,dp(48)));
        v.setPadding(dp(8),0,dp(8),0);tap(v,f);return v;
    }
    View symbol(LinearLayout p,String label,String shape,View.OnClickListener click){
        final android.graphics.Path path=strokes(shape);
        View v=new View(this){
            final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
            protected void onDraw(Canvas canvas){
                pen.setStrokeWidth(1.65f);pen.setStyle(Paint.Style.STROKE);pen.setStrokeCap(Paint.Cap.ROUND);
                pen.setColor(INK);pen.setStrokeJoin(Paint.Join.ROUND);
                canvas.save();canvas.translate(getWidth()/2f-dp(12),getHeight()/2f-dp(12));
                canvas.scale(dp(24)/24f,dp(24)/24f);canvas.drawPath(path,pen);canvas.restore();
            }
        };
        v.setContentDescription(label);tap(v,click);p.addView(v,dp(52),dp(52));return v;
    }
    static android.graphics.Path strokes(String shape){
        android.graphics.Path p=new android.graphics.Path();
        for(String line:shape.split(";")){
            String[] v=line.split(" ");
            p.moveTo(Float.parseFloat(v[0]),Float.parseFloat(v[1]));
            for(int i=2;i<v.length;i+=2)p.lineTo(Float.parseFloat(v[i]),Float.parseFloat(v[i+1]));
        }
        if(shape.startsWith("15 15"))p.addCircle(10,10,7,android.graphics.Path.Direction.CW);
        return p;
    }
    void layout(){
        page=new FrameLayout(this);page.setBackgroundColor(WHITE);
        if(Build.VERSION.SDK_INT>=35)page.setOnApplyWindowInsetsListener((v,i)->{
            Insets x=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
            v.setPadding(x.left,x.top,x.right,x.bottom);return i;
        });
        panel=column();panel.setPadding(dp(24),dp(10),dp(24),dp(4));
        LinearLayout title=row();panel.addView(title);
        TextView brand=text(title,"轻传",24,INK,true,0);weight(brand,1);
        manual=action(title,"•••",v->options());manual.setTextSize(18);manual.setContentDescription("连接设置");
        LinearLayout device=row();panel.addView(device);space(device,15,0);
        lamp=new View(this);device.addView(lamp,dp(9),dp(9));
        state=text(device,"正在连接",16,INK,true,0);weight(state,1);space(state,0,10);
        tap(device,v->chooseDevice());
        detail=text(panel,"",14,MUTED,false,4);detail.setLineSpacing(dp(3),1);
        nearby=column();panel.addView(nearby);
        shared=btn(panel,"发送",true,v->sendPending());
        cancel=btn(panel,"取消选择",false,v->{autoSend=false;resetPending();note("",0);actions();});
        controls=column();controls.setGravity(Gravity.CENTER);panel.addView(controls,-1,dp(222));
        View plus=new View(this){
            final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
            protected void onDraw(Canvas canvas){
                pen.setColor(INK);pen.setStrokeWidth(dp(3));pen.setStrokeCap(Paint.Cap.ROUND);
                canvas.drawLine(dp(8),dp(30),dp(52),dp(30),pen);canvas.drawLine(dp(30),dp(8),dp(30),dp(52),pen);
            }
        };
        controls.addView(plus,dp(60),dp(60));
        TextView choose=text(controls,"选择图片",20,INK,true,13);choose.setGravity(Gravity.CENTER);
        tap(controls,v->choose("image/*"));
        TextView moreFiles=action(controls,"其他文件  ·  剪贴板",v->sendMenu());
        moreFiles.setTextSize(13);moreFiles.setTextColor(MUTED);
        controls.setOnLongClickListener(v->{sendMenu();return true;});
        controls.setContentDescription("选择图片，长按显示其他发送方式");
        refresh=btn(panel,"重新查找设备",false,v->restart());
        bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);bar.setMax(100);
        panel.addView(bar,-1,dp(6));bar.setVisibility(View.GONE);
        progress=text(panel,"",13,MUTED,false,0);progress.setGravity(Gravity.CENTER);
        progress.setMaxLines(2);progress.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        history=column();
        View divider=new View(this);divider.setBackgroundColor(0xffeceef0);history.addView(divider,-1,dp(1));
        LinearLayout header=row();history.addView(header);space(header,10,0);
        historyTitle=text(header,"最近传输",19,INK,true,0);weight(historyTitle,1);
        tap(historyTitle,v->historyMenu());
        TextView gallery=action(header,"图片  ›",v->openPhoto(null));gallery.setTextColor(MUTED);
        clearHistory=action(header,"•••",v->historyMenu());clearHistory.setContentDescription("筛选和清空记录");
        rows=column();history.addView(rows);space(rows,5,0);
        try{
            JSONArray a=new JSONArray(getSharedPreferences("recent",0).getString("items","[]"));
            for(int i=0;i<a.length()&&i<30;i++)entries.add(a.getJSONObject(i));
        }catch(JSONException e){note("无法读取旧记录",0);}
        renderHistory();arrange();setContentView(page);
    }
    View lamp;
    FrameLayout shade;
    LinearLayout sheet;
    ScrollView paper;
    View previousFocus;
    EditText ipField;
    TextView error;
    static final String RELOAD="15 8 21 8 21 2;21 8 17 4 12 3 7 4 3 9 3 14 6 19 11 21 16 20 20 16";
    static final String PC="3 4 21 4 21 16 3 16 3 4;12 16 12 20;8 20 16 20";
    static final String UNLINK="8 5 11 2 16 2 21 7 21 11 18 14;15 19 12 22 8 22 3 17 3 13 6 10;3 3 21 21";
    static final String CHECK="4 12 10 18 20 6";
    static final String TRASH="3 6 21 6;9 6 9 3 15 3 15 6;6 6 7 21 17 21 18 6;10 10 10 17;14 10 14 17";
    static final String LIST="4 5 20 5;4 12 20 12;4 19 20 19";
    static final String DOWN="12 3 12 17;6 11 12 17 18 11;4 21 20 21";
    static final String UP="12 17 12 3;6 9 12 3 18 9;4 21 20 21";
    static final String ART="3 3 21 3 21 21 3 21 3 3;3 16 9 10 20 21;14 7 16 7 16 9 14 9 14 7";
    static final String FOLDER="2 5 9 5 12 8 22 8 22 20 2 20 2 5;2 11 22 11";
    View icon(String shape){
        android.graphics.Path path=strokes(shape);
        return new View(this){
            final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
            protected void onDraw(Canvas canvas){
                pen.setColor(INK);pen.setStrokeWidth(1.7f);pen.setStyle(Paint.Style.STROKE);
                pen.setStrokeJoin(Paint.Join.ROUND);pen.setStrokeCap(Paint.Cap.ROUND);
                canvas.save();canvas.scale(getWidth()/24f,getHeight()/24f);canvas.drawPath(path,pen);canvas.restore();
            }
        };
    }
    void dismissSheet(){
        if(shade==null)return;
        if(approval!=null){approval.complete(false);approval=null;}
        if(ipField!=null){
            android.view.inputmethod.InputMethodManager im=getSystemService(android.view.inputmethod.InputMethodManager.class);
            if(im!=null)im.hideSoftInputFromWindow(ipField.getWindowToken(),0);
        }
        deviceSheet=null;
        page.removeView(shade);sheet=null;shade=null;paper=null;ipField=null;error=null;
        bodyView.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        if(viewer!=null)viewer.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        if(previousFocus!=null&&previousFocus.isAttachedToWindow())previousFocus.requestFocus();
        previousFocus=null;
    }
    void beginSheet(){
        dismissSheet();previousFocus=getCurrentFocus();
        shade=new FrameLayout(this);shade.setOnClickListener(v->dismissSheet());
        sheet=column();paper=scroller(sheet);paper.setClickable(true);
        GradientDrawable surface=bg(WHITE,17);surface.setStroke(1,0xffdfe2e6);
        paper.setBackground(surface);paper.setClipToOutline(true);paper.setElevation(dp(10));
        bodyView.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        if(viewer!=null)viewer.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    }
    void present(View anchor){
        boolean menu=anchor!=null;
        int width=page.getWidth()-page.getPaddingLeft()-page.getPaddingRight();
        int height=page.getHeight()-page.getPaddingTop()-page.getPaddingBottom();
        if(width<=0||height<=0){width=dp(getResources().getConfiguration().screenWidthDp);height=dp(getResources().getConfiguration().screenHeightDp);}
        int cardWidth=Math.min(dp(menu?238:362),Math.max(1,width-dp(32)));
        FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(cardWidth,-2,Gravity.CENTER);
        if(menu){
            sheet.setPadding(dp(7),dp(7),dp(7),dp(7));
            Rect bounds=new Rect(0,0,anchor.getWidth(),anchor.getHeight());
            page.offsetDescendantRectToMyCoords(anchor,bounds);
            int right=(anchor==controls?bounds.centerX()+cardWidth/2:bounds.right)-page.getPaddingLeft();
            int top=bounds.top-page.getPaddingTop();
            paper.measure(View.MeasureSpec.makeMeasureSpec(cardWidth,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(Math.max(1,height-dp(20)),View.MeasureSpec.AT_MOST));
            int h=paper.getMeasuredHeight(),below=top+anchor.getHeight()+dp(2);
            if(anchor==controls)below=top+(anchor.getHeight()-h)/2;
            int y=below+h<=height-dp(10)?below:top-h-dp(2);
            if(y<dp(10))y=Math.max(dp(10),height-h-dp(10));
            p.gravity=Gravity.TOP|Gravity.LEFT;p.leftMargin=Math.max(dp(12),Math.min(width-dp(12)-cardWidth,right-cardWidth));
            p.topMargin=y;p.bottomMargin=dp(10);
        }else{
            shade.setBackgroundColor(0x320f1520);p.topMargin=p.bottomMargin=dp(12);
        }
        shade.addView(paper,p);page.addView(shade,-1,-1);
        shade.setFocusable(true);shade.requestFocus();
        if(ipField!=null){
            final EditText field=ipField;field.requestFocus();
            field.post(()->{
                if(field!=ipField)return;
                android.view.inputmethod.InputMethodManager im=getSystemService(android.view.inputmethod.InputMethodManager.class);
                if(im!=null)im.showSoftInput(field,android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
            });
        }
    }
    void option(String title,String shape,boolean selected,Runnable f){
        LinearLayout l=row();sheet.addView(l,-1,-2);l.setMinimumHeight(dp(48));
        l.setPadding(dp(12),dp(8),dp(12),dp(8));l.setBackground(bg(selected?0xfff1f3f5:WHITE,10));l.setClipToOutline(true);
        l.addView(icon(shape),dp(20),dp(20));
        TextView t=text(l,title,15,INK,false,0);weight(t,1);space(t,0,13);
        if(selected)l.addView(icon(CHECK),dp(17),dp(17));
        l.setContentDescription(title);l.setSelected(selected);
        tap(l,v->{dismissSheet();f.run();});l.setMinimumHeight(dp(48));
    }
    void rule(){
        View line=new View(this);line.setBackgroundColor(0xffe7e9ec);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,Math.max(1,dp(1)));
        p.setMargins(dp(10),dp(5),dp(10),dp(5));sheet.addView(line,p);
    }
    void header(String title,String message){
        beginSheet();sheet.setPadding(dp(21),dp(10),dp(21),dp(20));
        LinearLayout first=row();sheet.addView(first);
        TextView name=text(first,title,19,INK,true,0);weight(name,1);name.setMaxLines(2);name.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        View close=symbol(first,"关闭","5 5 19 19;19 5 5 19",v->dismissSheet());
        close.setLayoutParams(new LinearLayout.LayoutParams(dp(44),dp(46)));
        if(message!=null)text(sheet,message,14,MUTED,false,5).setLineSpacing(dp(4),1);
    }
    TextView footerButton(LinearLayout p,String title,boolean primary){
        TextView b=text(p,title,14,primary?WHITE:INK,true,0);
        b.setGravity(Gravity.CENTER);b.setBackground(bg(primary?INK:0xfff1f2f4,10));b.setClipToOutline(true);
        b.setMinWidth(dp(82));b.setPadding(dp(13),dp(10),dp(13),dp(10));
        b.setLayoutParams(new LinearLayout.LayoutParams(-2,-2));space(b,0,8);
        return b;
    }
    void finishSheet(String accept,Runnable action){
        LinearLayout footer=row();footer.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);sheet.addView(footer);space(footer,21,0);
        tap(footerButton(footer,accept==null?"完成":"取消",accept==null),v->dismissSheet());
        if(accept!=null)tap(footerButton(footer,accept,true),v->action.run());
        present(null);
    }
    void sendMenu(){
        beginSheet();option("发送剪贴板",UP,false,this::sendClip);
        option("选择其他文件",FOLDER,false,()->choose("*/*"));present(controls);
    }
    void queueText(CharSequence value){
        textBytes=value.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        pending.add(Uri.parse("litedrop:text"));
        pendingIds.add(Link.transferId());
    }
    void sendClip(){
        ClipboardManager clipboard=getSystemService(ClipboardManager.class);
        ClipData data=clipboard.getPrimaryClip();
        if(data==null||data.getItemCount()==0){toast("剪贴板为空");return;}
        ClipData.Item item=data.getItemAt(0);
        resetPending();
        if(item.getUri()!=null&&"content".equals(item.getUri().getScheme()))addUri(item.getUri());
        else if(item.getText()!=null&&item.getText().length()>0){
            queueText(item.getText());
        }
        if(pending.isEmpty()){toast("请复制图片、文字或链接");return;}
        autoSend=!connected;
        actions();
        if(connected)sendPending();else note("已排队，连接 "+get("name")+" 后发送",0);
    }
    void historyMenu(){
        beginSheet();
        String[] labels={"全部记录","只看接收","只看发送"},icons={LIST,DOWN,UP};
        for(int n=0;n<3;n++){
            final int k=n;option(labels[k],icons[k],filter==k,()->{filter=k;renderHistory();});
        }
        rule();option("清空记录",TRASH,false,()->{
            header("清空最近传输？","只移除此设备上的记录和缩略图，保留所有原文件。");
            finishSheet("清空",()->{dismissSheet();entries.clear();thumbs.evictAll();filter=0;persist();renderHistory();});
        });present(clearHistory);
    }
    boolean checkingUpdate;
    static boolean newer(String latest,String current){
        if(!latest.matches("[0-9]+[.][0-9]+[.][0-9]+"))throw new IllegalArgumentException();
        String[] remote=latest.split("[.]");
        String[] local=current.split("[.]");
        for(int i=0;i<3;i++){
            int comparison=Integer.compare(Integer.parseInt(remote[i]),Integer.parseInt(local[i]));
            if(comparison!=0)return comparison>0;
        }
        return false;
    }
    static final String RELEASE_PAGE="https://github.com/zzwang796-ctrl/LiteDrop/releases/latest";
    static java.net.HttpURLConnection openRelease(String url) throws IOException {
        java.net.HttpURLConnection connection=(java.net.HttpURLConnection)new java.net.URL(url).openConnection();
        connection.setConnectTimeout(10000);
        connection.setReadTimeout(10000);
        connection.setInstanceFollowRedirects(false);
        connection.setRequestProperty("User-Agent","LiteDrop");
        return connection;
    }
    static String latestVersion() throws IOException {
        java.net.HttpURLConnection connection=openRelease("https://api.github.com/repos/zzwang796-ctrl/LiteDrop/releases/latest");
        try{
            int status=connection.getResponseCode();
            if(status==403||status==429){
                connection.disconnect();
                connection=openRelease(RELEASE_PAGE);
                String location=connection.getHeaderField("Location");
                if(location==null)throw new IOException("Missing release location");
                return location.substring(location.lastIndexOf('/')+1).replaceFirst("^v","");
            }
            try(android.util.JsonReader reader=new android.util.JsonReader(new InputStreamReader(connection.getInputStream(),"UTF-8"))){
                reader.beginObject();
                while(reader.hasNext()){
                    if("tag_name".equals(reader.nextName()))return reader.nextString().replaceFirst("^v","");
                    reader.skipValue();
                }
                throw new IOException("Missing release tag");
            }
        }finally{connection.disconnect();}
    }
    void checkUpdate(){
        if(checkingUpdate)return;
        checkingUpdate=true;
        toast("正在检查更新…");
        new Thread(()->{
            try{
                String current=getPackageManager().getPackageInfo(getPackageName(),0).versionName;
                String latest=latestVersion();
                boolean available=newer(latest,current);
                ui.post(()->{
                    if(!visible||isDestroyed()||isFinishing())return;
                    if(!available){toast("已是最新版本 v"+current);return;}
                    if(sending||receiving||incoming||sheet!=null||viewer!=null){toast("发现新版 v"+latest);return;}
                    header("发现新版 v"+latest,"当前版本 v"+current+"，是否前往 GitHub 查看更新？");
                    finishSheet("查看新版",()->{
                        dismissSheet();
                        try{
                            startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(RELEASE_PAGE)));
                        }catch(ActivityNotFoundException e){toast("未找到浏览器");}
                    });
                });
            }catch(Exception e){
                showError("检查失败，请稍后重试");
            }finally{ui.post(()->checkingUpdate=false);}
        },"LiteDrop-Update").start();
    }
    void options(){
        if(!paired()){chooseDevice();return;}
        if(sending||receiving||incoming){toast("请等待当前传输完成");return;}
        beginSheet();
        TextView name=text(sheet,get("name"),15,INK,true,0);name.setSingleLine();name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        name.setPadding(dp(12),dp(10),dp(12),0);
        TextView ip=text(sheet,get("host"),13,MUTED,false,3);ip.setTypeface(Typeface.MONOSPACE);
        ip.setPadding(dp(12),0,dp(12),dp(7));rule();
        option("重新连接",RELOAD,false,this::restart);option("更新设备 IP",PC,false,()->{adding=false;input();});
        rule();option("解除设备配对",UNLINK,false,()->{
            header("解除设备配对？","将解除与 "+get("name")+" 的配对。重新连接前，请在对方设备上也解除配对。");
            finishSheet("解除配对",()->{
                if(receiving||incoming||sending){toast("请等传输完成再解除");return;}
                dismissSheet();stopLinks();autoSend=false;resetPending();
                devices.edit().remove(get("pin")).apply();
                prefs.edit().clear().apply();
                if(devices.getAll().isEmpty())restart();else selectDevice(devices.getAll().keySet().iterator().next());
            });
        });
        option("切换或添加设备",LIST,false,this::chooseDevice);
        option("检查更新",RELOAD,false,this::checkUpdate);
        present(manual);
    }
    void input(){
        header("设备 IPv4 地址","在对方设备的轻传里查看本机 IP。");
        ipField=new EditText(this);ipField.setSingleLine();ipField.setHint("192.168.1.100");ipField.setText(adding?"":get("host"));
        ipField.setInputType(InputType.TYPE_CLASS_PHONE);
        ipField.setKeyListener(android.text.method.DigitsKeyListener.getInstance("0123456789."));
        ipField.setRawInputType(InputType.TYPE_CLASS_PHONE);
        ipField.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        ipField.setTextColor(INK);ipField.setHintTextColor(MUTED);ipField.setTextSize(17);ipField.setTypeface(Typeface.MONOSPACE);
        ipField.setBackground(bg(0xfff5f6f8,11));ipField.setPadding(dp(14),dp(13),dp(14),dp(13));
        ipField.setSelectAllOnFocus(true);ipField.setContentDescription("设备 IPv4 地址");
        sheet.addView(ipField,-1,-2);space(ipField,16,0);
        error=text(sheet,"请输入有效的 IPv4 地址，每段为 0 到 255。",13,0xffa53131,false,9);error.setVisibility(View.GONE);
        ipField.setOnEditorActionListener((v,id,e)->{submitIp();return true;});
        finishSheet("连接",this::submitIp);
    }
    void submitIp(){
        if(ipField==null)return;
        String host=ipField.getText().toString().trim();
        if(!android.util.Patterns.IP_ADDRESS.matcher(host).matches()||!host.matches("([0-9]{1,3}\\.){3}[0-9]{1,3}")){
            error.setVisibility(View.VISIBLE);ipField.requestFocus();return;
        }
        dismissSheet();
        if(paired()&&!adding){updateHost(host);restart();}else pair(host,host);
    }
    void inspect(JSONObject item){
        boolean sent=item.optBoolean("sent");String uri=item.optString("uri");
        String stamp=new java.text.SimpleDateFormat("yyyy/MM/dd HH:mm:ss",Locale.CHINA).format(new Date(item.optLong("time")));
        header(item.optString("name"),(sent?"发送至 ":"接收自 ")+item.optString("peer"));
        LinearLayout info=column();info.setBackground(bg(0xfff5f6f8,11));info.setPadding(dp(14),dp(13),dp(14),dp(13));
        sheet.addView(info);space(info,14,0);
        text(info,stamp+"    ·    "+readableSize(item.optLong("size")),13,INK,false,0);
        text(info,item.optString("location"),13,MUTED,false,6);
        if(!sent&&item.optString("name").startsWith("轻传文字_")&&item.optString("name").endsWith(".txt")
                &&item.optLong("size")<=1048576&&!uri.isEmpty()){
            finishSheet("复制文字",()->{
                dismissSheet();
                try(InputStream stream=getContentResolver().openInputStream(Uri.parse(uri))){
                    ByteArrayOutputStream out=new ByteArrayOutputStream();
                    byte[] b=new byte[4096];
                    int n;
                    while((n=stream.read(b))>0){if(out.size()+n>1048576)throw new IOException();out.write(b,0,n);}
                    getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("轻传",out.toString("UTF-8")));
                    toast("已复制");
                }catch(Exception e){toast("无法读取文字");}
            });return;
        }
        if(sent||!uri.startsWith("content://media/")){finishSheet(null,null);return;}
        finishSheet("打开文件",()->{
            dismissSheet();
            try{
                Uri dest=Uri.parse(uri);String mime=getContentResolver().getType(dest);
                if(mime==null)throw new FileNotFoundException();
                startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(dest,mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
            }catch(Exception e){toast("文件已移动或没有可用的查看器");}
        });
    }
    ScrollView scroller(View child){
        ScrollView s=new ScrollView(this);s.addView(child);s.setVerticalScrollBarEnabled(false);return s;
    }
    void arrange(){
        for(LinearLayout l:new LinearLayout[]{panel,history})if(l.getParent()!=null)((ViewGroup)l.getParent()).removeView(l);
        if(bodyView!=null)page.removeView(bodyView);
        int width=getResources().getConfiguration().screenWidthDp;
        boolean wide=width>=760;
        LinearLayout body=wide?row():column();
        int height=getResources().getConfiguration().screenHeightDp;
        controls.getLayoutParams().height=dp(wide?Math.min(410,Math.max(208,height-285)):Math.min(245,Math.max(163,height/4)));
        if(wide){
            body.setGravity(Gravity.TOP);body.setPadding(0,dp(22),0,0);
            history.setPadding(dp(26),0,dp(24),dp(28));history.getChildAt(0).setVisibility(View.GONE);
            body.addView(scroller(panel),new LinearLayout.LayoutParams(0,-1,10));
            View line=new View(this);line.setBackgroundColor(0xffeceef0);body.addView(line,dp(1),-1);
            body.addView(scroller(history),new LinearLayout.LayoutParams(0,-1,12));
        }else{
            history.setPadding(dp(24),dp(9),dp(24),dp(24));history.getChildAt(0).setVisibility(View.VISIBLE);
            body.addView(panel);body.addView(history);
        }
        bodyView=wide?body:scroller(body);
        page.addView(bodyView,0,new FrameLayout.LayoutParams(width>(wide?1040:560)?dp(wide?1040:560):-1,-1,Gravity.CENTER_HORIZONTAL));
    }
    public void onConfigurationChanged(android.content.res.Configuration c){super.onConfigurationChanged(c);dismissSheet();arrange();}
    final ExecutorService previews=Executors.newSingleThreadExecutor();
    final ArrayList<JSONObject> album=new ArrayList<>();
    int photoIndex;
    volatile int request;
    LinearLayout viewer;
    PhotoView photo;
    TextView number,caption,metadata;
    View share,zoom,folderButton;
    boolean original;
    boolean imageItem(JSONObject j){
        return j.has("thumb")||j.optString("name").toLowerCase(Locale.ROOT).matches(".*\\.(png|jpe?g|webp|heic|heif|gif|bmp|avif|jfif)$");
    }
    void toast(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
    void openPhoto(JSONObject start){
        album.clear();
        for(JSONObject j:entries)if(imageItem(j))album.add(j);
        if(album.isEmpty()){toast("最近传输中还没有图片");return;}
        viewer=column();viewer.setClickable(true);viewer.setBackgroundColor(WHITE);
        LinearLayout head=row();viewer.addView(head);
        symbol(head,"返回","15 5 8 12 15 19",v->closePhoto());
        number=text(head,"",16,INK,true,0);weight(number,1);number.setGravity(Gravity.CENTER);
        TextView more=action(head,"•••",v->inspect(album.get(photoIndex)));more.setWidth(dp(52));more.setContentDescription("文件详情");
        photo=new PhotoView();viewer.addView(photo,new LinearLayout.LayoutParams(-1,0,1));
        caption=text(viewer,"",17,INK,true,9);caption.setGravity(Gravity.CENTER);
        caption.setMaxLines(1);caption.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);caption.setPadding(dp(16),0,dp(16),0);
        metadata=text(viewer,"",13,MUTED,false,6);metadata.setGravity(Gravity.CENTER);
        LinearLayout buttons=row();buttons.setGravity(Gravity.CENTER);viewer.addView(buttons);space(buttons,10,0);
        share=symbol(buttons,"分享原图","5 11 3 11 3 21 21 21 21 11 19 11;12 15 12 2;7 7 12 2 17 7",v->sharePhoto());
        zoom=symbol(buttons,"放大或还原","15 15 21 21;7 10 13 10;10 7 10 13",v->photo.toggle());
        folderButton=symbol(buttons,"查看保存位置","2 6 2 4 9 4 12 7 22 7 22 20 2 20 2 6;2 10 22 10",v->locate());
        for(View v:new View[]{share,zoom,folderButton})v.setLayoutParams(new LinearLayout.LayoutParams(dp(88),dp(62)));
        page.addView(viewer,-1,-1);
        display(Math.max(0,album.indexOf(start)));
    }
    public void onBackPressed(){if(shade!=null)dismissSheet();else if(viewer!=null)closePhoto();else super.onBackPressed();}
    void closePhoto(){
        request++;page.removeView(viewer);photo.setImageDrawable(null);viewer=null;photo=null;album.clear();
        share=zoom=folderButton=null;metadata=number=caption=null;
    }
    void locate(){
        JSONObject j=album.get(photoIndex);
        if(j.optBoolean("sent")){inspect(j);return;}
        try{
            Uri dir=DocumentsContract.buildDocumentUri("com.android.externalstorage.documents","primary:Pictures/轻传");
            Intent i=new Intent(Intent.ACTION_VIEW).setDataAndType(dir,DocumentsContract.Document.MIME_TYPE_DIR);
            startActivity(i);
        }catch(RuntimeException unavailable){toast("图片保存在 Pictures/轻传");}
    }
    void sharePhoto(){
        if(!original){toast("原图不可用，无法分享");return;}
        Uri uri=Uri.parse(album.get(photoIndex).optString("uri"));
        if(!"content".equals(uri.getScheme())){toast("请从系统相册分享此图片");return;}
        try{
            String type=getContentResolver().getType(uri);
            Intent i=new Intent(Intent.ACTION_SEND).setType(type!=null&&type.startsWith("image/")?type:"image/*");
            i.putExtra(Intent.EXTRA_STREAM,uri);i.setClipData(ClipData.newRawUri("图片",uri));
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(i,"分享图片"));
        }catch(RuntimeException unavailable){toast("原图暂时无法分享");}
    }
    Bitmap decode(Uri uri)throws IOException{
        if(Build.VERSION.SDK_INT>=28){
            try{return ImageDecoder.decodeBitmap(ImageDecoder.createSource(getContentResolver(),uri),(decoder,info,src)->{
                int w=info.getSize().getWidth(),h=info.getSize().getHeight();
                double scale=Math.min(1,Math.min(3840.0/Math.max(w,h),Math.sqrt(7000000.0/w/h)));
                decoder.setTargetSize(Math.max(1,(int)(w*scale)),Math.max(1,(int)(h*scale)));
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            });}catch(IOException|RuntimeException unsupported){/* Try the stream decoder below. */}
        }
        BitmapFactory.Options opts=new BitmapFactory.Options();opts.inJustDecodeBounds=true;
        try(InputStream in=getContentResolver().openInputStream(uri)){BitmapFactory.decodeStream(in,null,opts);}
        opts.inSampleSize=1;
        while(Math.max(opts.outWidth,opts.outHeight)/opts.inSampleSize>2400)opts.inSampleSize*=2;
        opts.inJustDecodeBounds=false;
        try(InputStream in=getContentResolver().openInputStream(uri)){return BitmapFactory.decodeStream(in,null,opts);}
    }
    void display(int i){
        if(i<0||i>=album.size())return;
        int id=++request;photoIndex=i;JSONObject item=album.get(i);
        number.setText((i+1)+" / "+album.size());caption.setText(item.optString("name"));
        String text=(item.optBoolean("sent")?"已发送":"已接收")+"   ·   "+readableSize(item.optLong("size"))+"   ·   "+when(item.optLong("time"));
        String uri=item.optString("uri");
        Bitmap thumb=thumbs.get(item.optString("id"));
        photo.setImageBitmap(thumb);photo.reset();photo.setContentDescription(item.optString("name"));
        metadata.setText(text);share.setAlpha(.35f);original=false;
        previews.execute(()->{
            if(id!=request)return;
            Bitmap full=null;
            try{
                if(uri.startsWith("content://")||uri.startsWith("file:///"))full=decode(Uri.parse(uri));
            }catch(IOException|RuntimeException ignored){/* The user may have moved the original. */}
            Bitmap loaded=full;
            ui.post(()->{
                if(id!=request||viewer==null||isDestroyed())return;
                original=loaded!=null;
                if(original){
                    photo.setImageBitmap(loaded);photo.reset();
                    if(uri.startsWith("content://"))share.setAlpha(1f);
                }else metadata.setText(thumb==null?"原图不可用，左右滑动查看其他图片":"仅显示缩略图  ·  原图不可用");
            });
        });
    }
    class PhotoView extends ImageView {
        float scale=1,x,y,downX,downY,prevX,prevY;
        boolean multi;
        final ScaleGestureDetector pinch;
        final GestureDetector taps;
        PhotoView(){
            super(Main.this);setScaleType(ScaleType.MATRIX);setClickable(true);
            pinch=new ScaleGestureDetector(Main.this,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
                public boolean onScale(ScaleGestureDetector d){resize(scale*d.getScaleFactor(),d.getFocusX(),d.getFocusY());return true;}
            });
            taps=new GestureDetector(Main.this,new GestureDetector.SimpleOnGestureListener(){
                public boolean onDown(MotionEvent e){return true;}
                public boolean onDoubleTap(MotionEvent e){resize(scale>1?1:2.5f,e.getX(),e.getY());multi=true;return true;}
            });
        }
        void toggle(){resize(scale>1?1:2.5f,getWidth()/2f,getHeight()/2f);}
        void reset(){scale=1;x=y=0;apply();}
        void resize(float value,float fx,float fy){
            float old=scale;scale=Math.min(10,Math.max(1,value));
            x=(x-fx+getWidth()/2f)*scale/old+fx-getWidth()/2f;
            y=(y-fy+getHeight()/2f)*scale/old+fy-getHeight()/2f;apply();
        }
        void apply(){
            if(getDrawable()==null||getWidth()==0||getHeight()==0)return;
            float w=getDrawable().getIntrinsicWidth(),h=getDrawable().getIntrinsicHeight();
            float ratio=Math.min(getWidth()/w,getHeight()/h)*scale;
            float mx=Math.max(0,(ratio*w-getWidth())/2),my=Math.max(0,(ratio*h-getHeight())/2);
            x=Math.max(-mx,Math.min(x,mx));y=Math.max(-my,Math.min(y,my));
            Matrix m=new Matrix();m.setScale(ratio,ratio);m.postTranslate((getWidth()-ratio*w)/2+x,(getHeight()-ratio*h)/2+y);
            setImageMatrix(m);
        }
        protected void onSizeChanged(int w,int h,int oldw,int oldh){super.onSizeChanged(w,h,oldw,oldh);reset();}
        public boolean onTouchEvent(MotionEvent e){
            int action=e.getActionMasked();float a=e.getX(),b=e.getY();
            if(action==MotionEvent.ACTION_DOWN){downX=prevX=a;downY=prevY=b;multi=false;}
            if(e.getPointerCount()>1)multi=true;
            pinch.onTouchEvent(e);taps.onTouchEvent(e);
            if(!multi&&action==MotionEvent.ACTION_MOVE&&scale>1){x+=a-prevX;y+=b-prevY;apply();}
            if(!multi&&action==MotionEvent.ACTION_UP&&scale==1&&Math.abs(a-downX)>dp(44)&&Math.abs(a-downX)>Math.abs(b-downY)*1.3f)
                display(photoIndex+(a<downX?1:-1));
            prevX=a;prevY=b;return true;
        }
    }
    void persist(){
        getSharedPreferences("recent",0).edit().putString("items",new JSONArray(entries).toString()).apply();
    }
    String readableSize(long bytes){
        if(bytes<1024)return bytes+" B";
        int unit=0;double n=bytes;while(n>=1024&&unit<3){unit++;n/=1024;}
        return String.format(Locale.US,"%.1f %s",n,new String[]{"B","KB","MB","GB"}[unit]);
    }
    String when(long t){
        java.text.SimpleDateFormat day=new java.text.SimpleDateFormat("yyyyMMdd",Locale.ROOT);
        String format=day.format(new Date(t)).equals(day.format(new Date()))?"HH:mm":"MM/dd HH:mm";
        return new java.text.SimpleDateFormat(format,Locale.CHINA).format(new Date(t));
    }
    void renderHistory(){
        clearHistory.setVisibility(entries.isEmpty()?View.GONE:View.VISIBLE);
        historyTitle.setText(new String[]{"最近传输","最近接收","最近发送"}[filter]);
        rows.removeAllViews();
        for(JSONObject item:entries){
            boolean sent=item.optBoolean("sent");
            if(filter!=0&&filter!=(sent?2:1))continue;
            if(rows.getChildCount()>0){
                View rule=new View(this);rule.setBackgroundColor(0x14638096);rows.addView(rule,-1,dp(1));space(rule,0,56);
            }
            LinearLayout line=row();rows.addView(line);line.setPadding(0,dp(12),0,dp(12));
            String name=item.optString("name");
            FrameLayout icon=new FrameLayout(this);line.addView(icon,dp(46),dp(46));
            icon.setBackground(bg(0xfff1f2f4,12));icon.setClipToOutline(true);
            TextView ext=new TextView(this);ext.setGravity(Gravity.CENTER);ext.setTextColor(MUTED);
            ext.setTextSize(12);ext.setTypeface(Typeface.DEFAULT_BOLD);
            String suffix=name.substring(name.lastIndexOf('.')+1).toUpperCase(Locale.ROOT);
            ext.setText(suffix.length()>0&&suffix.length()<=4?suffix:"文件");icon.addView(ext,-1,-1);
            String key=item.optString("id");
            Bitmap bmp=thumbs.get(key);
            if(bmp==null&&item.has("thumb")){
                byte[] data=android.util.Base64.decode(item.optString("thumb"),android.util.Base64.DEFAULT);
                bmp=BitmapFactory.decodeByteArray(data,0,data.length);if(bmp!=null)thumbs.put(key,bmp);
            }
            if(bmp!=null){
                ImageView photo=new ImageView(this);photo.setScaleType(ImageView.ScaleType.CENTER_CROP);photo.setImageBitmap(bmp);icon.addView(photo,-1,-1);
            }
            LinearLayout info=column();line.addView(info);weight(info,1);space(info,0,11);
            TextView title=text(info,name,14,INK,true,0);title.setSingleLine();title.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            TextView meta=text(info,(sent?"已发送":"已接收")+"   ·   "+readableSize(item.optLong("size")),12,MUTED,false,5);
            TextView time=text(line,when(item.optLong("time")),12,MUTED,false,0);
            time.setLayoutParams(new LinearLayout.LayoutParams(-2,-2));space(time,0,6);
            tap(line,b->{if(imageItem(item))openPhoto(item);else inspect(item);});
        }
        if(rows.getChildCount()==0){
            TextView empty=text(rows,filter==0?"还没有传输记录":filter==1?"还没有接收文件":"还没有发送文件",15,INK,true,26);
            empty.setGravity(Gravity.CENTER);
            TextView sub=text(rows,"最近 30 条记录只保存在本机",13,MUTED,false,7);sub.setGravity(Gravity.CENTER);sub.setPadding(0,0,0,dp(26));
        }
    }
    final Runnable redraw=()->{persist();renderHistory();};
    void record(boolean sent,String name,long size,Uri source,String location){
        record(sent,name,size,source,location,get("name"));
    }
    void record(boolean sent,String name,long size,Uri source,String location,String peerName){
        JSONObject item=new JSONObject();
        try{
            item.put("sent",sent).put("name",name).put("time",System.currentTimeMillis()).put("size",size)
                .put("peer",peerName).put("id",UUID.randomUUID().toString()).put("location",location);
            if(source!=null&&(!sent||imageItem(item)))item.put("uri",source.toString());
        }catch(JSONException e){return;}
        entries.add(0,item);if(entries.size()>30)entries.remove(30);
        ui.removeCallbacks(redraw);ui.postDelayed(redraw,80);
        if(source==null||!name.toLowerCase(Locale.ROOT).matches(".*\\.(png|jpe?g|webp|heic|heif|gif|bmp|avif)$"))return;
        images.execute(()->{
            try{
                Bitmap small;
                small=null;
                if(Build.VERSION.SDK_INT>=29){
                    try{small=getContentResolver().loadThumbnail(source,new android.util.Size(112,112),null);}
                    catch(IOException|RuntimeException unsupported){/* Try a sampled stream. */}
                }
                if(small==null){
                    BitmapFactory.Options opts=new BitmapFactory.Options();opts.inJustDecodeBounds=true;
                    try(InputStream in=getContentResolver().openInputStream(source)){BitmapFactory.decodeStream(in,null,opts);}
                    opts.inSampleSize=1;while(Math.max(opts.outWidth,opts.outHeight)/opts.inSampleSize>192)opts.inSampleSize*=2;
                    opts.inJustDecodeBounds=false;
                    try(InputStream in=getContentResolver().openInputStream(source)){small=BitmapFactory.decodeStream(in,null,opts);}
                }
                if(small==null)return;final Bitmap tile=small;
                ByteArrayOutputStream out=new ByteArrayOutputStream();
                small.compress(Bitmap.CompressFormat.JPEG,78,out);
                String encoded=android.util.Base64.encodeToString(out.toByteArray(),android.util.Base64.NO_WRAP);
                ui.post(()->{
                    if(!entries.contains(item)||isDestroyed())return;
                    try{item.put("thumb",encoded);}catch(JSONException ignored){return;}
                    thumbs.put(item.optString("id"),tile);
                    ui.removeCallbacks(redraw);ui.postDelayed(redraw,120);
                });
            }catch(IOException|RuntimeException ignored){/* A revoked photo grant leaves the extension tile. */}
        });
    }
    SharedPreferences devices;
    final ExecutorService service=Executors.newSingleThreadExecutor();
    volatile Mobile mobile;
    volatile int foreground;
    volatile boolean incoming;
    volatile String devicePin;
    CompletableFuture<Boolean> approval;
    boolean adding;
    LinearLayout deviceSheet;
    JSONObject profile(String pin){
        try{return new JSONObject(devices.getString(pin,"{}"));}
        catch(JSONException e){return new JSONObject();}
    }
    void remember(String pin,String key,String host,String name,boolean direct){
        try{
            JSONObject profile=new JSONObject().put("pin",pin).put("key",key).put("host",host)
                    .put("name",name).put("direct",direct);
            devices.edit().putString(pin,profile.toString()).apply();
        }catch(JSONException e){throw new IllegalStateException(e);}
    }
    void selectDevice(String pin){
        JSONObject peer=profile(pin);
        if(!peer.has("key")||sending||receiving||incoming){toast("请等传输完成后再切换");return;}
        autoSend=false;
        if(!pending.isEmpty())note("目标已切换，确认后点击发送",0);
        stopLinks();
        SharedPreferences.Editor edit=prefs.edit().clear();
        for(String field:new String[]{"key","pin","host","name"})edit.putString(field,peer.optString(field));
        edit.apply();
        restart();
    }
    void chooseDevice(){
        if(sending||receiving||incoming){toast("正在传输，请稍后再切换");return;}
        header("发送到",null);
        deviceSheet=sheet;
        for(String id:devices.getAll().keySet()){
            JSONObject p=profile(id);
            option(p.optString("name")+"  ·  "+p.optString("host"),PC,id.equals(get("pin")),()->selectDevice(id));
        }
        rule();
        TextView searching=text(sheet,"正在查找附近设备…",13,MUTED,false,8);
        final LinearLayout container=sheet;
        if(!paired())option("检查更新",RELOAD,false,this::checkUpdate);
        option("手动输入 IP",RELOAD,false,()->{adding=true;input();});
        finishSheet(null,null);
        service.execute(()->{
            Map<String,String> found=new LinkedHashMap<>();
            try{found.putAll(Link.discover());}catch(IOException e){showError("请检查局域网连接");}
            String local=localAddress();
            ui.post(()->{
                if(!visible||container!=sheet)return;
                searching.setText("附近设备  ·  本机 "+local);
                for(Map.Entry<String,String> d:found.entrySet()){
                    String host=d.getKey();
                    String name=d.getValue().isEmpty()?host:d.getValue();
                    option(name+"  ·  "+host,PC,false,()->pair(host,name));
                    View item=sheet.getChildAt(sheet.getChildCount()-1);
                    sheet.removeView(item);sheet.addView(item,sheet.getChildCount()-2);
                }
            });
        });
    }
    String localAddress(){
        try{
            for(java.net.NetworkInterface ni:Collections.list(java.net.NetworkInterface.getNetworkInterfaces()))
                for(java.net.InetAddress a:Collections.list(ni.getInetAddresses()))
                    if(a instanceof java.net.Inet4Address&&a.isSiteLocalAddress())return a.getHostAddress();
        }catch(IOException ignored){}
        return "IP 暂不可用";
    }
    void showError(String message){ui.post(()->{if(visible)toast(message);});}
    void startMobile(){
        final int session=++foreground;
        service.execute(()->{
            try{
                final String alias="LiteDropMobile";
                java.security.KeyStore store=java.security.KeyStore.getInstance("AndroidKeyStore");
                store.load(null);
                if(!store.containsAlias(alias)){
                    java.security.KeyPairGenerator generator=java.security.KeyPairGenerator.getInstance("EC","AndroidKeyStore");
                    generator.initialize(new android.security.keystore.KeyGenParameterSpec.Builder(alias,
                            android.security.keystore.KeyProperties.PURPOSE_SIGN|android.security.keystore.KeyProperties.PURPOSE_VERIFY)
                            .setAlgorithmParameterSpec(new java.security.spec.ECGenParameterSpec("secp256r1"))
                            .setDigests("NONE","SHA-256","SHA-384","SHA-512")
                            .setCertificateNotAfter(new Date(System.currentTimeMillis()+20L*365*86400000)).build());
                    generator.generateKeyPair();
                }
                if(session!=foreground)return;
                Mobile next=new Mobile(null,store,null,alias,Build.MODEL,new Mobile.Host(){
                    public boolean approve(String name,String code)throws Exception{
                        CompletableFuture<Boolean> answer=new CompletableFuture<>();
                        ui.post(()->{
                            if(session!=foreground||(shade!=null&&deviceSheet!=sheet)||sending||receiving||incoming){answer.complete(false);return;}
                            header("允许 "+name+" 配对？","请核对对方设备上的六位配对码");
                            approval=answer;
                            TextView value=text(sheet,code,30,INK,true,14);
                            value.setGravity(Gravity.CENTER);
                            finishSheet("允许配对",()->{answer.complete(true);dismissSheet();});
                        });
                        try{return answer.get(60,TimeUnit.SECONDS);}
                        finally{ui.post(()->{if(approval==answer)dismissSheet();});}
                    }
                    public void remember(String name,String ip,String pin,String token)throws Exception{
                        FutureTask<Void> task=new FutureTask<>(()->{
                            if(session!=foreground)throw new IOException();
                            Main.this.remember(pin,token,ip,name,true);
                            if(!sending&&!receiving&&!incoming&&pending.isEmpty())selectDevice(pin);
                            else toast("已配对 "+name+"，点击设备名称可切换");
                            return null;
                        });
                        ui.post(task);task.get(6,TimeUnit.SECONDS);
                    }
                    public String peer(String key){
                        if(session!=foreground||key.length()!=64)return null;
                        for(String id:devices.getAll().keySet()){
                            JSONObject p=profile(id);
                            if(p.optBoolean("direct")&&key.equals(p.optString("key")))return p.optString("name");
                        }
                        return null;
                    }
                    public void receive(Link l,String sender,String name,long size)throws Exception{
                        if(session!=foreground)throw new IOException();
                        incoming=true;
                        int g=generation.get();
                        show(g,()->{awake();note("接收自 "+sender+"  ·  "+name,0);});
                        try{
                            String[] saved=save(l,name,size,g);
                            ui.post(()->{
                                if(isDestroyed())return;
                                record(false,name,size,Uri.parse(saved[1]),saved[0],sender);
                                note("已接收  "+name,100);
                            });
                        }finally{incoming=false;ui.post(Main.this::awake);}
                    }
                    public void failed(Exception e){
                        if(session==foreground)showError("设备直连中断，请重新打开轻传");
                    }
                });
                devicePin=next.pin;
                mobile=next;
                if(session!=foreground)next.close();else next.start();
            }catch(Exception e){
                if(session==foreground)showError("本机直连接收未启动，可继续连接电脑");
            }
        });
    }
    String get(String k){return prefs.getString(k,"");}
    boolean paired(){return !get("key").isEmpty();}
    void actions(){
        shared.setVisibility(pending.isEmpty()?View.GONE:View.VISIBLE);
        cancel.setVisibility(pending.isEmpty()||sending?View.GONE:View.VISIBLE);shared.setText((textBytes!=null?"发送文字":"发送 "+pending.size()+" 个文件")+(paired()?"到 "+get("name"):" · 请先选择设备"));shared.setEnabled(connected&&!sending);
        shared.setAlpha(shared.isEnabled()?1f:.55f);
        controls.setVisibility((connected||paired())&&!sending&&pending.isEmpty()?View.VISIBLE:View.GONE);
        
        refresh.setVisibility(connected?View.GONE:View.VISIBLE);
        manual.setText(paired()?"•••":"添加设备");
    }
    public void onCreate(Bundle b){
        super.onCreate(b);prefs=getSharedPreferences("peer",0);
        devices=getSharedPreferences("devices",0);
        if(paired()&&!devices.contains(get("pin")))remember(get("pin"),get("key"),get("host"),get("name"),false);
        layout();handle(getIntent());
        if(Build.VERSION.SDK_INT<29&&checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)!=PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE},7);
    }
    public void onRequestPermissionsResult(int c,String[] p,int[] result){super.onRequestPermissionsResult(c,p,result);if(visible)restart();}
    protected void onNewIntent(Intent i){super.onNewIntent(i);dismissSheet();if(viewer!=null)closePhoto();handle(i);}
    void handle(Intent i){
        if(Intent.ACTION_SEND_MULTIPLE.equals(i.getAction())||Intent.ACTION_SEND.equals(i.getAction())){
            if(sending){note("正在发送，请稍后再分享",0);return;}
            autoSend=false;resetPending();
            if(Intent.ACTION_SEND.equals(i.getAction()))addUri(i.getParcelableExtra(Intent.EXTRA_STREAM));
            else{
                ArrayList<Uri> list=i.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
                if(list!=null)for(Object u:list)addUri(u);
            }
            CharSequence text=i.getCharSequenceExtra(Intent.EXTRA_TEXT);
            if(pending.isEmpty()&&text!=null&&text.length()>0)queueText(text);
            if(pending.isEmpty())note("请分享文字、图片或文件",0);
        }
        actions();
    }
    void addUri(Object v){if(v instanceof Uri&&"content".equals(((Uri)v).getScheme())){pending.add((Uri)v);pendingIds.add(Link.transferId());}}
    protected void onStart(){super.onStart();visible=true;startMobile();restart();}
    protected void onStop(){visible=false;foreground++;
        if(approval!=null||deviceSheet!=null)dismissSheet();
        Mobile server=mobile;
        if(server!=null)service.execute(server::close);
        if(sending||receiving||incoming)note("传输已中断，请重新发送",0);stopLinks();super.onStop();}
    protected void onDestroy(){service.shutdown();request++;previews.shutdownNow();ui.removeCallbacks(redraw);persist();images.shutdownNow();listener.shutdownNow();uploader.shutdownNow();super.onDestroy();}
    void stopLinks(){
        generation.incrementAndGet();synchronized(reconnect){reconnect.notifyAll();}connected=false;receiving=false;sending=false;
        Link a=down,b=up;if(a!=null)a.close();if(b!=null)b.close();
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }
    void awake(){
        if(sending||receiving||incoming)getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }
    boolean live(int g){return visible&&generation.get()==g;}
    void show(int g,Runnable f){ui.post(()->{if(live(g))f.run();});}
    void note(String s,int pct){
        if(pct==100){progress.setAlpha(.35f);progress.animate().alpha(1f).setDuration(200).start();}
        progress.setText(s);bar.setProgress(pct);bar.setVisibility(pct>0&&pct<100?View.VISIBLE:View.GONE);}
    void status(String a,String b){state.setText(a);detail.setText(b);detail.setVisibility(connected?View.GONE:View.VISIBLE);lamp.setBackground(bg(connected?0xff22b982:0xffa2a9b0,10));nearby.removeAllViews();actions();}
    void updateHost(String host){
        prefs.edit().putString("host",host).apply();
        remember(get("pin"),get("key"),host,get("name"),profile(get("pin")).optBoolean("direct"));
    }
    void restart(){
        stopLinks();int g=generation.get();
        if(Build.VERSION.SDK_INT<29&&checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)!=PackageManager.PERMISSION_GRANTED){
            status("需要存储权限","请在系统设置中允许轻传保存文件");return;
        }
        status(paired()?"正在连接 "+get("name"):"正在查找设备","请打开对方的轻传，确保设备在同一网络");
        listener.execute(()->{
            if(!live(g))return;
            if(paired())connect(g);
            else{
                Map<String,String> peers=new LinkedHashMap<>();
                try{peers.putAll(Link.discover());}catch(Exception e){show(g,()->note("搜索失败，可手动输入 IP",0));}
                show(g,()->{
                    status(peers.isEmpty()?"暂未找到设备":"选择一台设备",peers.isEmpty()?"点添加设备查看本机 IP 或手动连接":"首次连接请核对两端的配对码");
                    for(Map.Entry<String,String> p:peers.entrySet())btn(nearby,p.getValue()+"  ·  "+p.getKey(),true,v->pair(p.getKey(),p.getValue().isEmpty()?p.getKey():p.getValue()));
                });
            }
        });
    }
    void pair(String host,String name){
        if(sending||incoming||receiving)return;
        if(!pending.isEmpty())note("配对完成后，请确认发送目标",0);
        autoSend=false;
        stopLinks();int g=generation.get();status("正在连接",name+"  ·  "+host);
        listener.execute(()->{
            try(Link l=new Link()){
                down=l;if(!live(g))return;l.open(host,"");
                if(l.pin.equals(devicePin))throw new IOException("请选择其他设备");
                if(devices.contains(l.pin)){
                    show(g,()->{
                        JSONObject known=profile(l.pin);
                        remember(l.pin,known.optString("key"),host,known.optString("name"),known.optBoolean("direct"));
                        selectDevice(l.pin);
                    });
                    return;
                }
                String code=l.request(Build.MODEL,devicePin);
                show(g,()->status("配对码   "+code,"请在对方设备上核对并允许配对"));
                String key=l.finishPair();
                show(g,()->{
                    remember(l.pin,key,host,name,l.mobile);
                    selectDevice(l.pin);
                });
            }catch(Exception e){show(g,()->status("未能配对",reason(e)));}
        });
    }
    String reason(Exception e){
        String s=e.getMessage();
        return s!=null&&s.matches(".*[一-龥].*")?s:"请保持两端轻传打开并连接同一网络";
    }
    void connect(int g){
        String key=get("key"),pin=get("pin");
        int failures=0;boolean legacy=false;
        while(live(g)){
            String host=get("host");
            if(failures==2||(failures>2&&failures%4==0)){
                try{for(String addr:Link.discover().keySet()){
                    if(!live(g))return;
                    if(!host.equals(addr))try(Link probe=new Link()){probe.open(addr,pin);host=addr;break;}catch(Exception ignored){}
                }}catch(IOException ignored){}
            }
            final String current=host;
            try(Link l=new Link()){
                down=l;if(!live(g))return;l.open(host,pin);
                if(legacy)l.listen(key);
                else if(!l.listen4(key)){legacy=true;continue;}
                modern=l.modern;
                failures=0;
                show(g,()->{
                    if(!current.equals(get("host")))updateHost(current);
                    connected=true;
                    status(get("name")+"  ▾","已连接  ·  可接收文件\n"+current);
                    if(autoSend){autoSend=false;sendPending();}
                });
                while(live(g)){
                    String name=l.next();long length=Long.parseLong(l.read());
                    if(length<0||length>Link.MAX)throw new IOException("文件大小超出限制");
                    if(l.modern){
                        if(l.offer.equals(get("lastReceived"))){l.write("DONE");continue;}
                        l.write("OK");
                    }
                    show(g,()->{receiving=true;awake();note("正在接收  "+name,0);});
                    String[] where=save(l,name,length,g);
                    if(l.modern&&key.equals(get("key")))prefs.edit().putString("lastReceived",l.offer).apply();
                    show(g,()->{receiving=false;awake();note("已存到"+where[0]+"  ·  "+name,100);record(false,name,length,where[1]==null?null:Uri.parse(where[1]),where[0]);});
                    l.write("OK");
                }
            }catch(Exception e){
                failures++;
                show(g,()->{
                    if(receiving)note("接收未完成，请检查剩余空间并重发",0);
                    receiving=false;awake();connected=false;status("等待 "+get("name")+"  ▾",reason(e)+"  ·  自动重试中");
                });
                try{synchronized(reconnect){if(live(g))reconnect.wait(failures==1?240:failures==2?650:Math.min(4500,failures*550));}}
                catch(InterruptedException end){return;}
            }
        }
    }
    boolean autoSend;
    void choose(String mime){
        if(receiving||incoming){note("请等当前接收完成后再选择",0);return;}if(Build.VERSION.SDK_INT>=33&&"image/*".equals(mime)){
            Intent picker=new Intent(MediaStore.ACTION_PICK_IMAGES).setType(mime);
            picker.putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX,MediaStore.getPickImagesMaxLimit());
            try{startActivityForResult(picker,5);return;}catch(ActivityNotFoundException unavailable){/* Fall back to DocumentsUI. */}
        }
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mime);
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);startActivityForResult(i,5);
    }
    protected void onActivityResult(int request,int result,Intent i){
        super.onActivityResult(request,result,i);if(request!=5||result!=RESULT_OK||i==null)return;
        autoSend=false;resetPending();
        if(i.getClipData()!=null)for(int n=0;n<i.getClipData().getItemCount();n++)addUri(i.getClipData().getItemAt(n).getUri());
        else addUri(i.getData());
        if(connected)sendPending();
        else{
            autoSend=!pending.isEmpty();
            if(autoSend)note("已排队，连接 "+get("name")+" 后发送",0);
        }
        actions();
    }
    void sendPending(){
        if(!connected||sending||pending.isEmpty())return;
        int g=generation.get();sending=true;autoSend=false;awake();actions();
        ArrayList<Uri> batch=new ArrayList<>(pending);
        ArrayList<String> ids=new ArrayList<>(pendingIds);
        boolean reuse=modern;
        final byte[] textData=textBytes;
        String pin=get("pin"),key=get("key");
        uploader.execute(()->{
            Link link=null;
            try{
                int index=0;
                for(Uri uri:batch){
                    if(!live(g))return;
                    String name="文件_"+System.currentTimeMillis();long size=-1;
                    if(textData!=null){
                        name="轻传文字_"+System.currentTimeMillis()+".txt";size=textData.length;
                    }else try(Cursor c=getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE},null,null,null)){
                        if(c!=null&&c.moveToFirst()){
                            if(!c.isNull(0))name=c.getString(0);
                            if(!c.isNull(1))size=c.getLong(1);
                        }
                    }
                    if(size<0)throw new IOException("无法获取大小，请先保存到本机");
                    if(size>Link.MAX)throw new IOException("单个文件不能超过 16 GB");
                    final String line=(++index)+" / "+batch.size()+"    "+name;
                    final String id=ids.get(index-1);
                    for(int attempt=0;;attempt++){
                        if(!live(g))return;
                        try(InputStream in=textData==null?getContentResolver().openInputStream(uri):new ByteArrayInputStream(textData)){
                            if(in==null)throw new FileNotFoundException();
                            if(link==null){
                                link=new Link();up=link;if(!live(g))return;
                                link.open(get("host"),pin);
                                if(reuse)link.beginBatch(key);
                            }
                            Link.Meter m=meter(g,"发送中  "+line);
                            if(reuse)link.sendItem(id,name,size,in,m);
                            else{link.send(key,name,size,in,m);link.close();link=null;}
                            break;
                        }catch(IOException ex){
                            if(link!=null){link.close();link=null;}
                            if(!reuse||attempt>=2||ex instanceof FileNotFoundException)throw ex;
                            int retry=attempt+1;
                            show(g,()->note("连接中断，正在重试 "+retry+" / 2  ·  "+line,0));
                            synchronized(reconnect){if(live(g))reconnect.wait(400L*retry);}
                        }
                    }
                    final String sentName=name;final long sentSize=size;show(g,()->{int at=pendingIds.indexOf(id);if(at<0)return;pending.remove(at);pendingIds.remove(at);if(pending.isEmpty())textBytes=null;actions();record(true,sentName,sentSize,uri,"已保存到对方设备");});
                }
                show(g,()->note("已发送 "+batch.size()+" 个文件到 "+get("name"),100));
            }catch(Exception e){show(g,()->note("发送失败  ·  "+reason(e),0));}
            finally{if(link!=null)link.close();show(g,()->{sending=false;awake();actions();});}
        });
    }
    Link.Meter meter(int g,String label){
        return new Link.Meter(){
            public void update(int percent){show(g,()->note(label,percent));}
            public void progress(int percent,double rate,long remaining){
                String value=String.format(Locale.CHINA,"%d%%   %.1f MB/s   剩余约 %.0f 秒",percent,rate/1e6,Math.ceil(remaining/rate));
                show(g,()->note(value+"  ·  "+label,percent));
            }
        };
    }
    String[] save(Link l,String name,long size,int g)throws Exception{String savedUri=null;
        String ext=name.substring(name.lastIndexOf('.')+1).toLowerCase(Locale.ROOT);
        String type=MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
        boolean image=type!=null&&type.startsWith("image/")&&!type.contains("svg");
        String path=(image?Environment.DIRECTORY_PICTURES:Environment.DIRECTORY_DOWNLOADS)+"/轻传";
        Link.Meter meter=meter(g,"接收中  "+name);
        if(Build.VERSION.SDK_INT>=29){
            ContentValues cv=new ContentValues();
            cv.put(MediaStore.MediaColumns.DISPLAY_NAME,name);
            cv.put(MediaStore.MediaColumns.MIME_TYPE,type==null?"application/octet-stream":type);
            cv.put(MediaStore.MediaColumns.RELATIVE_PATH,path);
            cv.put(MediaStore.MediaColumns.IS_PENDING,1);
            ContentResolver r=getContentResolver();
            Uri dest=r.insert(image?MediaStore.Images.Media.EXTERNAL_CONTENT_URI:MediaStore.Downloads.EXTERNAL_CONTENT_URI,cv);
            if(dest==null)throw new IOException("无法创建文件");
            boolean ok=false;
            try{
                try(OutputStream out=r.openOutputStream(dest)){l.receive(out,size,meter);}
                cv.clear();cv.put(MediaStore.MediaColumns.IS_PENDING,0);
                if(r.update(dest,cv,null,null)==0)throw new IOException("保存失败");
                ok=true;savedUri=dest.toString();
            }finally{if(!ok)r.delete(dest,null,null);}
        }else{
            File dir=new File(Environment.getExternalStorageDirectory(),path);dir.mkdirs();
            File tmp=File.createTempFile("drop",".part",dir);
            try{
                try(FileOutputStream out=new FileOutputStream(tmp)){l.receive(out,size,meter);}
                File target=new File(dir,name);
                for(int n=2;target.exists();n++)target=new File(dir,n+"_"+name);
                if(!tmp.renameTo(target))throw new IOException("保存失败");
                savedUri=Uri.fromFile(target).toString();MediaScannerConnection.scanFile(this,new String[]{target.getPath()},null,null);
            }finally{tmp.delete();}
        }
        return new String[]{image?"相册「轻传」":"下载「轻传」",savedUri};
    }
}

