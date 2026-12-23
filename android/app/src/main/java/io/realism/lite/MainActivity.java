package io.realism.lite;

import android.app.*;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.http.SslError;
import android.net.Uri;
import android.os.*;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.*;
import android.webkit.*;
import android.widget.*;
import android.util.AtomicFile;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.JSONObject;

public final class MainActivity extends Activity {
    private static final int BG=0xff141719,PANEL=0xff222729,ACCENT=0xff94d3b3,TEXT=0xffeef3f0,MUTED=0xffa4b0aa;
    private static final int MAX_TABS=12;
    private final ArrayList<Tab> tabs=new ArrayList<>();
    private int active=0;
    private FrameLayout content;
    private LinearLayout browserRoot;
    private EditText address;
    private ImageButton back,forward,reload,tabsButton;
    private ProgressBar pageProgress;
    private int managerPage=0;
    private static final int LINE=0xff343e3b, INK=0xff15291f;
    private TextView scheme;
    private AtomicFile vaultFile;
    private Vault vault;
    private boolean manager=false, destroyed=false;
    private volatile long generation=0;
    private final Handler timer=new Handler(Looper.getMainLooper());
    private final Runnable idle=()->{if(manager){lock();renderManager();toast("Хранилище заблокировано");}};
    private String fillScript;
    private static final int EXPORT_VAULT=101, IMPORT_VAULT=102;
    // Only ciphertext survives opening the system picker, never a decrypted vault or master password.
    private byte[] pendingExport,pendingImport;
    private long importSerial;
    private boolean loadingImport;
    private AlertDialog importDialog;

    private static final class Tab {
        WebView view; String title="Новая вкладка";boolean loading=false,failed=false;
    }
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        WebView.setWebContentsDebuggingEnabled(false);
        vaultFile=new AtomicFile(new File(getFilesDir(),"passwords.rlv"));
        try(InputStream s=getAssets().open("fill.js")){ByteArrayOutputStream o=new ByteArrayOutputStream();byte[] buf=new byte[4096];int n;while((n=s.read(buf))!=-1)o.write(buf,0,n);fillScript=o.toString(StandardCharsets.UTF_8.name());}catch(Exception e){fillScript=null;}
        tabs.add(new Tab());makeBrowser();showBrowser();
    }
    private int dp(float n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private GradientDrawable bg(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
    private Drawable ripple(int color,int radius){return new RippleDrawable(ColorStateList.valueOf(0x33ffffff),bg(color,radius),bg(Color.WHITE,radius));}
    private LinearLayout col(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private LinearLayout row(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.HORIZONTAL);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    private TextView label(String s,int size,int color){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);return t;}
    private TextView heading(String s,int size){TextView t=label(s,size,TEXT);t.setTypeface(null,Typeface.BOLD);return t;}
    private Button button(String text,Runnable r){
        Button b=new Button(this);b.setText(text);b.setAllCaps(false);b.setTextColor(TEXT);b.setTextSize(14);b.setSingleLine(false);b.setHorizontallyScrolling(false);
        b.setMinWidth(0);b.setMinimumWidth(0);b.setMinHeight(dp(48));b.setMinimumHeight(dp(48));b.setPadding(dp(10),dp(8),dp(10),dp(8));
        b.setBackground(ripple(PANEL,12));b.setOnClickListener(v->r.run());return b;
    }
    private void selected(Button b,boolean selected){b.setBackground(ripple(selected?ACCENT:PANEL,12));b.setTextColor(selected?INK:TEXT);b.setSelected(selected);}
    private Button accent(String text,Runnable r){Button b=button(text,r);selected(b,true);return b;}
    private EditText input(String hint,boolean secret){
        EditText e=new EditText(this);e.setSingleLine(true);e.setTextColor(TEXT);e.setHintTextColor(MUTED);e.setHint(hint);e.setTextSize(16);
        e.setMinHeight(dp(48));e.setPadding(dp(12),dp(10),dp(12),dp(10));e.setBackground(bg(PANEL,12));
        e.setInputType(secret?InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD:InputType.TYPE_CLASS_TEXT);
        e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);return e;
    }
    private void add(LinearLayout l,View v){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.setMargins(0,dp(5),0,dp(5));l.addView(v,p);}
    private void gap(LinearLayout l,int n){View v=new View(this);l.addView(v,new LinearLayout.LayoutParams(dp(n),dp(n)));}
    private void divider(LinearLayout l){View v=new View(this);v.setBackgroundColor(LINE);l.addView(v,new LinearLayout.LayoutParams(-1,dp(1)));}
    private void weighted(LinearLayout l,View v){l.addView(v,new LinearLayout.LayoutParams(0,-2,1));}
    private LinearLayout card(){LinearLayout l=col();l.setBackground(bg(PANEL,16));l.setPadding(dp(12),dp(10),dp(12),dp(10));return l;}
    private void toast(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
    private Tab current(){return tabs.get(active);}
    private String currentUrl(){return current().view==null?"":Objects.toString(current().view.getUrl(),"");}

    // Resolution-independent, consistent toolbar symbols. TalkBack uses the content descriptions.
    private final class Symbol extends Drawable {
        final String kind; final int color,count; final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        Symbol(String kind,int color,int count){this.kind=kind;this.color=color;this.count=count;}
        @Override public int getIntrinsicWidth(){return dp(24);}
        @Override public int getIntrinsicHeight(){return dp(24);}
        @Override public void draw(Canvas c){
            Rect b=getBounds();float scale=Math.min(b.width(),b.height())/24f;
            c.save();c.translate(b.exactCenterX()-12*scale,b.exactCenterY()-12*scale);c.scale(scale,scale);
            paint.setColor(color);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(1.9f);paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeJoin(Paint.Join.ROUND);
            switch(kind){
                case "back": c.drawLine(20,12,4,12,paint);c.drawLine(4,12,11,5,paint);c.drawLine(4,12,11,19,paint);break;
                case "forward":case "go":c.drawLine(4,12,20,12,paint);c.drawLine(20,12,13,5,paint);c.drawLine(20,12,13,19,paint);break;
                case "reload": c.drawArc(4,4,20,20,40,300,false,paint);c.drawLine(20,4,20,10,paint);c.drawLine(20,10,14,10,paint);break;
                case "home": {Path p=new Path();p.moveTo(3,10);p.lineTo(12,3);p.lineTo(21,10);p.lineTo(19,10);p.lineTo(19,21);p.lineTo(14,21);p.lineTo(14,15);p.lineTo(10,15);p.lineTo(10,21);p.lineTo(5,21);p.lineTo(5,10);p.close();c.drawPath(p,paint);break;}
                case "tabs":c.drawRoundRect(4,4,20,20,3,3,paint);paint.setStyle(Paint.Style.FILL);paint.setTextSize(count>=10?9:11);paint.setTextAlign(Paint.Align.CENTER);paint.setTypeface(Typeface.DEFAULT_BOLD);c.drawText(String.valueOf(count),12,16,paint);break;
                case "key":c.drawCircle(8,8,4.5f,paint);c.drawLine(11.5f,11.5f,21,21,paint);c.drawLine(16,16,19,13,paint);c.drawLine(19,19,22,16,paint);break;
                case "lock":c.drawRoundRect(5,10,19,21,2.5f,2.5f,paint);c.drawArc(8,3,16,12,180,180,false,paint);c.drawLine(8,7.5f,8,10,paint);c.drawLine(16,7.5f,16,10,paint);c.drawLine(12,14,12,17,paint);break;
                case "close":c.drawLine(6,6,18,18,paint);c.drawLine(18,6,6,18,paint);break;
                default: c.drawLine(12,4,12,20,paint);c.drawLine(4,12,20,12,paint);
            }c.restore();
        }
        @Override public void setAlpha(int a){paint.setAlpha(a);}
        @Override public void setColorFilter(ColorFilter f){paint.setColorFilter(f);}
        @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    }
    private ImageButton icon(String kind,String description,boolean primary,Runnable action){
        ImageButton b=new ImageButton(this);b.setImageDrawable(new Symbol(kind,primary?INK:TEXT,0));
        b.setScaleType(ImageView.ScaleType.CENTER);b.setBackground(ripple(primary?ACCENT:BG,12));b.setContentDescription(description);b.setTooltipText(description);
        b.setMinimumWidth(0);b.setMinimumHeight(dp(48));b.setPadding(0,0,0,0);
        b.setOnClickListener(v->action.run());return b;
    }
    private void addIcon(LinearLayout row,ImageButton b){row.addView(b,new LinearLayout.LayoutParams(dp(48),dp(48)));}
    private void tool(LinearLayout row,ImageButton b){row.addView(b,new LinearLayout.LayoutParams(0,dp(52),1));}
    // Avoid overly wide reading/form columns on tablets; still fill a narrow handset.
    private final class BoundedColumn extends LinearLayout {
        private final int limit;
        BoundedColumn(int maxDp){super(MainActivity.this);limit=dp(maxDp);setOrientation(VERTICAL);}
        @Override protected void onMeasure(int widthSpec,int heightSpec){
            int width=MeasureSpec.getSize(widthSpec);
            if(width>limit&&MeasureSpec.getMode(widthSpec)!=MeasureSpec.UNSPECIFIED)widthSpec=MeasureSpec.makeMeasureSpec(limit,MeasureSpec.EXACTLY);
            super.onMeasure(widthSpec,heightSpec);
        }
    }
    private ScrollView scrollColumn(LinearLayout page,boolean centered){
        ScrollView sc=new ScrollView(this);sc.setFillViewport(true);sc.setClipToPadding(false);sc.setVerticalScrollBarEnabled(false);
        FrameLayout holder=new FrameLayout(this);holder.addView(page,new FrameLayout.LayoutParams(-1,-2,centered?Gravity.CENTER:Gravity.TOP|Gravity.CENTER_HORIZONTAL));
        sc.addView(holder,new ScrollView.LayoutParams(-1,-2));return sc;
    }
    private void makeBrowser(){
        browserRoot=col();browserRoot.setBackgroundColor(BG);browserRoot.setFocusableInTouchMode(true);
        // Full-width address field (no competing brand or text buttons).
        LinearLayout urlRow=row();urlRow.setPadding(dp(8),dp(6),dp(8),dp(6));
        LinearLayout addressBox=row();addressBox.setBackground(bg(PANEL,14));addressBox.setPadding(dp(9),0,0,0);
        scheme=label("",11,MUTED);scheme.setSingleLine(true);scheme.setTypeface(null,Typeface.BOLD);addressBox.addView(scheme,new LinearLayout.LayoutParams(-2,-2));
        address=input("Поиск или адрес",false);address.setBackgroundColor(Color.TRANSPARENT);address.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);address.setImeOptions(EditorInfo.IME_ACTION_GO);address.setSelectAllOnFocus(true);address.setPadding(dp(6),dp(10),dp(8),dp(10));
        addressBox.addView(address,new LinearLayout.LayoutParams(0,-2,1));urlRow.addView(addressBox,new LinearLayout.LayoutParams(0,-2,1));gap(urlRow,6);
        addIcon(urlRow,icon("go","Перейти",true,()->navigate(address.getText().toString())));browserRoot.addView(urlRow);
        address.setOnEditorActionListener((v,a,event)->{if(a==EditorInfo.IME_ACTION_GO||(event!=null&&event.getKeyCode()==KeyEvent.KEYCODE_ENTER&&event.getAction()==KeyEvent.ACTION_DOWN)){navigate(address.getText().toString());return true;}return false;});
        pageProgress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);pageProgress.setIndeterminate(true);pageProgress.setIndeterminateTintList(ColorStateList.valueOf(ACCENT));pageProgress.setVisibility(View.INVISIBLE);browserRoot.addView(pageProgress,new LinearLayout.LayoutParams(-1,dp(2)));
        content=new FrameLayout(this);content.setBackgroundColor(BG);browserRoot.addView(content,new LinearLayout.LayoutParams(-1,0,1));
        divider(browserRoot);
        LinearLayout nav=row();nav.setPadding(dp(6),dp(2),dp(6),dp(2));
        back=icon("back","Назад",false,()->{if(current().view!=null)current().view.goBack();});
        forward=icon("forward","Вперёд",false,()->{if(current().view!=null)current().view.goForward();});
        reload=icon("reload","Обновить",false,()->{if(current().view!=null)current().view.reload();});
        tabsButton=icon("tabs","Вкладки",false,this::showTabs);tabsButton.setOnLongClickListener(v->{newTab();return true;});
        tool(nav,back);tool(nav,forward);tool(nav,reload);tool(nav,icon("home","Главная",false,()->{Tab t=current();dispose(t);t.title="Новая вкладка";showBrowser();}));
        tool(nav,tabsButton);tool(nav,icon("key","Менеджер паролей",false,this::openManager));browserRoot.addView(nav);
        // Keep the content area usable when a soft keyboard is open.
        browserRoot.getViewTreeObserver().addOnGlobalLayoutListener(()->{
            if(!browserRoot.isAttachedToWindow())return;
            boolean keyboard=false;
            if(Build.VERSION.SDK_INT>=30){WindowInsets w=browserRoot.getRootWindowInsets();keyboard=w!=null&&w.isVisible(WindowInsets.Type.ime());}
            else{Rect r=new Rect();browserRoot.getWindowVisibleDisplayFrame(r);keyboard=browserRoot.getRootView().getHeight()-r.height()>dp(145);}
            int visibility=keyboard?View.GONE:View.VISIBLE;if(nav.getVisibility()!=visibility)nav.setVisibility(visibility);
        });
    }
    private void hideKeyboard(){
        View focus=getCurrentFocus();
        if(focus!=null){InputMethodManager ime=(InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);if(ime!=null)ime.hideSoftInputFromWindow(focus.getWindowToken(),0);focus.clearFocus();}
    }
    private void showBrowser(){
        hideKeyboard();manager=false;managerPage=0;pendingImport=null;loadingImport=false;importSerial++;lock();
        if(browserRoot.getParent()!=null)((android.view.ViewGroup)browserRoot.getParent()).removeView(browserRoot);
        setContentView(browserRoot);content.removeAllViews();
        Tab t=current();
        if(t.view==null){
            LinearLayout home=new BoundedColumn(480);home.setGravity(Gravity.CENTER_HORIZONTAL);home.setPadding(dp(20),dp(20),dp(20),dp(20));
            TextView mark=label("r.",54,ACCENT);mark.setTypeface(null,Typeface.BOLD);mark.setGravity(Gravity.CENTER);add(home,mark);
            TextView title=heading("Realism Lite",28);title.setGravity(Gravity.CENTER);add(home,title);gap(home,12);
            EditText search=input("Введите запрос или адрес",false);search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);add(home,search);
            search.setOnEditorActionListener((v,a,event)->{if(a==EditorInfo.IME_ACTION_SEARCH){navigate(search.getText().toString());return true;}return false;});
            add(home,accent("Искать",()->navigate(search.getText().toString())));gap(home,12);
            LinearLayout shortcuts=row();weighted(shortcuts,button("Wikipedia",()->navigate("https://www.wikipedia.org/")));gap(shortcuts,8);weighted(shortcuts,button("DuckDuckGo",()->navigate("https://duckduckgo.com/")));add(home,shortcuts);
            content.addView(scrollColumn(home,true),new FrameLayout.LayoutParams(-1,-1));
        }else{
            if(t.view.getParent()!=null)((android.view.ViewGroup)t.view.getParent()).removeView(t.view);
            content.addView(t.view,new FrameLayout.LayoutParams(-1,-1));t.view.onResume();
        }
        browserRoot.requestFocus();updateNav();
    }
    private void updateNav(){
        if(manager||destroyed)return;
        String u=currentUrl();if(!address.hasFocus()&&!u.contentEquals(address.getText()))address.setText(u);
        String protocol=u.startsWith("https:")?"HTTPS":u.startsWith("http:")?"HTTP":"";
        scheme.setText(protocol);scheme.setVisibility(protocol.isEmpty()?View.GONE:View.VISIBLE);scheme.setTextColor("HTTPS".equals(protocol)?ACCENT:MUTED);
        back.setEnabled(current().view!=null&&current().view.canGoBack());forward.setEnabled(current().view!=null&&current().view.canGoForward());reload.setEnabled(current().view!=null);
        for(ImageButton b:new ImageButton[]{back,forward,reload})b.setAlpha(b.isEnabled()?1f:.38f);
        tabsButton.setImageDrawable(new Symbol("tabs",TEXT,tabs.size()));tabsButton.setContentDescription("Вкладки: "+tabs.size());tabsButton.setTooltipText("Вкладки (удерживайте для новой)");
        pageProgress.setVisibility(current().loading?View.VISIBLE:View.INVISIBLE);
    }
    private void navigate(String raw){
        String url=Navigation.destination(raw);if(url==null){toast("Недопустимый адрес");return;}
        hideKeyboard();Tab t=current();if(t.view==null)t.view=createWeb(t);showBrowser();
        t.loading=true;t.failed=false;t.view.loadUrl(url);address.setText(url);pageProgress.setVisibility(View.VISIBLE);
    }
    private WebView createWeb(Tab t){
        WebView w=new WebView(this);WebSettings s=w.getSettings();s.setJavaScriptEnabled(true);s.setDomStorageEnabled(true);s.setAllowFileAccess(false);s.setAllowContentAccess(false);s.setAllowFileAccessFromFileURLs(false);s.setAllowUniversalAccessFromFileURLs(false);s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);s.setSafeBrowsingEnabled(true);s.setJavaScriptCanOpenWindowsAutomatically(false);s.setSupportMultipleWindows(false);s.setSaveFormData(false);
        w.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        CookieManager.getInstance().setAcceptThirdPartyCookies(w,false);
        w.setDownloadListener((u,a,c,m,len)->toast("Загрузки файлов в этой версии отключены"));
        w.setWebChromeClient(new WebChromeClient(){
            @Override public void onReceivedTitle(WebView view,String title){t.title=title==null?"Вкладка":title;updateNav();}
            @Override public void onPermissionRequest(PermissionRequest request){request.deny();}
            @Override public void onGeolocationPermissionsShowPrompt(String origin,GeolocationPermissions.Callback cb){cb.invoke(origin,false,false);}
        });
        w.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest r){return !Navigation.allowed(r.getUrl().toString());}
            @Override public void onPageStarted(WebView view,String u,android.graphics.Bitmap f){t.loading=true;t.failed=false;updateNav();}
            @Override public void onPageFinished(WebView view,String u){t.loading=false;updateNav();}
            @Override public void doUpdateVisitedHistory(WebView view,String url,boolean reload){updateNav();}
            @Override public void onReceivedSslError(WebView view,SslErrorHandler h,SslError error){t.failed=true;h.cancel();toast("Ошибка сертификата HTTPS. Соединение остановлено.");}
            @Override public void onReceivedError(WebView view,WebResourceRequest r,WebResourceError e){if(r.isForMainFrame()){t.failed=true;t.loading=false;updateNav();toast("Не удалось загрузить страницу");}}
            @Override public boolean onRenderProcessGone(WebView view,RenderProcessGoneDetail detail){if(view.getParent()!=null)((android.view.ViewGroup)view.getParent()).removeView(view);view.destroy();t.view=null;t.title="Вкладка закрыта";if(t==current()&&!manager)showBrowser();return true;}
        });
        return w;
    }
    private void newTab(){if(tabs.size()>=MAX_TABS){toast("Лимит вкладок");return;}tabs.add(new Tab());active=tabs.size()-1;showBrowser();}
    private void showTabs(){
        hideKeyboard();LinearLayout list=col();list.setPadding(dp(12),dp(8),dp(12),dp(8));
        ScrollView sc=new ScrollView(this);sc.addView(list);
        AlertDialog d=new AlertDialog.Builder(this).setTitle("Вкладки · "+tabs.size()).setView(sc)
            .setNegativeButton("Закрыть",null).setPositiveButton("Новая вкладка",(x,y)->newTab()).create();
        for(int i=0;i<tabs.size();i++){
            final int index=i;Tab t=tabs.get(i);LinearLayout line=row();line.setBackground(bg(PANEL,12));line.setPadding(dp(4),dp(2),dp(4),dp(2));
            LinearLayout name=col();name.setPadding(dp(10),dp(10),dp(6),dp(10));name.setBackground(ripple(PANEL,10));name.setFocusable(true);
            TextView title=heading(t.title==null||t.title.isEmpty()?"Новая вкладка":t.title,16);title.setMaxLines(2);title.setEllipsize(TextUtils.TruncateAt.END);name.addView(title);
            String u=t.view==null?"Новая страница":Objects.toString(t.view.getUrl(),"");TextView detail=label((i==active?"Активная · ":"")+u,12,i==active?ACCENT:MUTED);detail.setMaxLines(1);detail.setEllipsize(TextUtils.TruncateAt.END);name.addView(detail);
            name.setOnClickListener(v->{d.dismiss();active=index;showBrowser();});name.setContentDescription((i==active?"Активная вкладка: ":"Открыть вкладку: ")+title.getText());
            line.addView(name,new LinearLayout.LayoutParams(0,-2,1));
            addIcon(line,icon("close","Закрыть вкладку: "+title.getText(),false,()->{d.dismiss();closeTab(index);showTabs();}));
            add(list,line);
        }
        d.show();
    }
    private void closeTab(int i){Tab t=tabs.remove(i);dispose(t);if(tabs.isEmpty())tabs.add(new Tab());if(i<active)active--;if(active>=tabs.size())active=tabs.size()-1;showBrowser();}
    private void dispose(Tab t){if(t.view!=null){if(t.view.getParent()!=null)((android.view.ViewGroup)t.view.getParent()).removeView(t.view);t.view.stopLoading();t.view.destroy();t.view=null;t.loading=false;t.failed=false;}}
    private void lock(){if(importDialog!=null)importDialog.dismiss();if(secretDialog!=null)secretDialog.dismiss();generation++;timer.removeCallbacks(idle);if(vault!=null){vault.close();vault=null;}}
    private void touch(){timer.removeCallbacks(idle);if(manager&&vault!=null)timer.postDelayed(idle,300000);}
    @Override public void onUserInteraction(){super.onUserInteraction();touch();}
    private void openManager(){hideKeyboard();manager=true;managerPage=0;content.removeAllViews();renderManager();}
    private boolean exists(){return vaultFile.getBaseFile().exists()||new File(vaultFile.getBaseFile().getPath()+".bak").exists();}
    private void field(LinearLayout parent,String name,EditText edit){add(parent,label(name,13,MUTED));add(parent,edit);}
    private FrameLayout dialogField(EditText edit){FrameLayout f=new FrameLayout(this);f.setPadding(dp(20),dp(8),dp(20),dp(12));f.addView(edit,new FrameLayout.LayoutParams(-1,-2));return f;}
    private void renderManager(){
        if(!manager||destroyed)return;touch();
        LinearLayout frame=col();frame.setBackgroundColor(BG);frame.setFocusableInTouchMode(true);
        LinearLayout head=row();head.setPadding(dp(6),dp(4),dp(6),dp(4));addIcon(head,icon("back","Вернуться к браузеру",false,this::showBrowser));
        TextView title=heading("Пароли",23);title.setMaxLines(2);head.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        if(vault!=null)addIcon(head,icon("lock","Заблокировать хранилище",false,()->{hideKeyboard();lock();renderManager();}));
        frame.addView(head);divider(frame);
        LinearLayout root=new BoundedColumn(620);root.setPadding(dp(16),dp(12),dp(16),dp(18));
        ScrollView sc=scrollColumn(root,false);
        LinearLayout sections=row();sections.setPadding(dp(10),dp(8),dp(10),dp(6));
        if(vault!=null)frame.addView(sections);
        frame.addView(sc,new LinearLayout.LayoutParams(-1,0,1));setContentView(frame);frame.requestFocus();
        if(vault==null){
            final boolean create=!exists();if(loadingImport)add(root,label("Читаем зашифрованный файл…",14,ACCENT));if(pendingImport!=null)add(root,label("Выбрана зашифрованная копия. После разблокировки подтвердите импорт.",14,ACCENT));add(root,label(create?"Создать мастер-пароль (не менее 12 символов). Восстановление невозможно.":"Введите мастер-пароль.",14,TEXT));
            EditText m=input("Мастер-пароль",true),confirm=input("Повторить мастер-пароль",true);add(root,label("Мастер-пароль",13,MUTED));add(root,m);if(create){add(root,label("Повторите пароль",13,MUTED));add(root,confirm);}
            Button open=accent(create?"Создать":"Разблокировать",()->{});
            open.setEnabled(!loadingImport);open.setOnClickListener(v->{String raw=m.getText().toString();
                if(raw.length()>1024||raw.isEmpty()||(create&&(raw.codePointCount(0,raw.length())<12||!raw.equals(confirm.getText().toString())))){toast("Проверьте мастер-пароль");return;}
                char[] secret=raw.toCharArray();m.setText("");confirm.setText("");open.setEnabled(false);final long ticket=++generation;
                new Thread(()->{Vault result=null;try{result=create?Vault.create(vaultFile,secret):Vault.open(vaultFile,secret);}catch(Exception ignored){}finally{Arrays.fill(secret,'\0');}
                    final Vault ready=result;runOnUiThread(()->{if(destroyed||!manager||generation!=ticket){if(ready!=null)ready.close();return;}if(ready==null){toast("Неверный пароль, повреждённый или недоступный файл");open.setEnabled(true);}else{vault=ready;if(pendingImport!=null)managerPage=2;renderManager();}});
                },"vault-kdf").start();
            });add(root,open);return;
        }

        LinearLayout records=col(),editor=col(),transfer=col();
        root.addView(records,new LinearLayout.LayoutParams(-1,-2));root.addView(editor,new LinearLayout.LayoutParams(-1,-2));root.addView(transfer,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout[] pages={records,editor,transfer};Button[] choices=new Button[3];String[] captions={"Записи","Добавить","Перенос"};
        java.util.function.IntConsumer select=(index)->{
            hideKeyboard();managerPage=index;
            for(int i=0;i<pages.length;i++){pages[i].setVisibility(i==index?View.VISIBLE:View.GONE);selected(choices[i],i==index);}
            sc.scrollTo(0,0);
        };
        for(int i=0;i<choices.length;i++){final int index=i;choices[i]=button(captions[i],()->select.accept(index));if(i>0)gap(sections,6);weighted(sections,choices[i]);}
        add(records,heading("Сохранённые записи",21));
        EditText filter=input("Поиск по сайту или логину",false);filter.setImeOptions(EditorInfo.IME_ACTION_DONE);add(records,filter);
        // Dedicated add/edit page keeps the list and the keyboard from competing for space.
        TextView editTitle=heading("Новая запись",21);add(editor,editTitle);
        EditText site=input("https://example.com",false),user=input("Логин",false),pass=input("Пароль",true);
        site.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
        String origin=Navigation.origin(currentUrl());if(origin!=null)site.setText(origin);
        field(editor,"Сайт (HTTPS)",site);field(editor,"Логин",user);field(editor,"Пароль",pass);
        LinearLayout actions=row();
        Button reveal=button("Показать",()->{});
        Runnable showPass=()->{pass.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);pass.setSelection(pass.length());reveal.setText("Скрыть");};
        reveal.setOnClickListener(v->{boolean hidden=(pass.getInputType()&InputType.TYPE_MASK_VARIATION)==InputType.TYPE_TEXT_VARIATION_PASSWORD;
            if(hidden)showPass.run();else{pass.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);pass.setSelection(pass.length());reveal.setText("Показать");}});
        weighted(actions,button("Генерировать",()->{pass.setText(Crypto.password());showPass.run();}));gap(actions,8);weighted(actions,reveal);add(editor,actions);
        add(editor,accent("Сохранить",()->{if(vault==null)return;try{vault.save(site.getText().toString().trim(),user.getText().toString(),pass.getText().toString());pass.setText("");hideKeyboard();managerPage=0;toast("Сохранено");renderManager();}catch(Exception e){toast("Укажите HTTPS-адрес, пароль и проверьте доступ к файлу");}}));
        add(editor,button("Отмена",()->{pass.setText("");managerPage=0;renderManager();}));
        LinearLayout list=col();add(records,list);
        Runnable update=()->{list.removeAllViews();if(vault==null)return;String q=filter.getText().toString().toLowerCase(Locale.ROOT);
            for(VaultEntry e:vault.entries){
                if(!(e.origin+" "+e.username).toLowerCase(Locale.ROOT).contains(q))continue;
                LinearLayout item=card();TextView name=heading(e.origin,16);name.setBreakStrategy(android.text.Layout.BREAK_STRATEGY_SIMPLE);add(item,name);
                add(item,label(e.username.isEmpty()?"Без логина":e.username,14,MUTED));
                if(e.origin.equals(Navigation.origin(currentUrl())))add(item,accent("Заполнить на сайте",()->confirmFill(e)));
                LinearLayout entryActions=row();
                weighted(entryActions,button("Показать",()->showSecret(e)));gap(entryActions,6);
                weighted(entryActions,button("Изменить",()->{editTitle.setText("Редактировать запись");site.setText(e.origin);user.setText(e.username);pass.setText(e.password);pass.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);reveal.setText("Показать");select.accept(1);}));gap(entryActions,6);
                weighted(entryActions,button("Удалить",()->new AlertDialog.Builder(this).setMessage("Удалить запись?").setNegativeButton("Отмена",null).setPositiveButton("Удалить",(d,w)->{if(vault!=null)try{vault.delete(e);renderManager();toast("Удалено");}catch(Exception x){toast("Не удалось удалить");}}).show()));
                add(item,entryActions);add(list,item);
            }
            if(list.getChildCount()==0){LinearLayout empty=card();add(empty,heading(q.isEmpty()?"Нет сохранённых паролей":"Ничего не найдено",16));if(q.isEmpty())add(empty,accent("Добавить пароль",()->select.accept(1)));add(list,empty);}
        };
        filter.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int c,int f){}public void onTextChanged(CharSequence s,int a,int b,int c){update.run();}public void afterTextChanged(android.text.Editable e){}});update.run();
        add(transfer,heading("Перенос хранилища",21));
        add(transfer,label("Переносите зашифрованный файл .rlv между устройствами без сервера. При конфликте паролей импорт отменяется.",14,MUTED));
        add(transfer,accent("Экспорт .rlv",this::exportVault));add(transfer,button("Выбрать файл для импорта",this::chooseImport));
        if(pendingImport!=null){LinearLayout ready=card();add(ready,label("Зашифрованная копия готова к импорту.",14,ACCENT));add(ready,accent("Импортировать копию",this::importSelected));add(ready,button("Отменить импорт",()->{pendingImport=null;renderManager();}));add(transfer,ready);}
        select.accept(pendingImport!=null?2:managerPage);
    }
    private void exportVault(){
        if(vault==null)return;
        try{
            pendingExport=vault.exportSnapshot();
            Intent pick=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE,"realism-backup.rlv");
            startActivityForResult(pick,EXPORT_VAULT);
            lock();renderManager();
        }catch(Exception e){pendingExport=null;toast("Не удалось подготовить зашифрованную копию");}
    }
    private void chooseImport(){
        pendingImport=null;importSerial++;
        try{
            Intent pick=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
            startActivityForResult(pick,IMPORT_VAULT);lock();renderManager();
        }catch(Exception e){toast("Не удалось открыть выбор файла");}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=EXPORT_VAULT&&request!=IMPORT_VAULT)return;
        final Uri uri=result==RESULT_OK&&data!=null?data.getData():null;
        if(request==EXPORT_VAULT){
            final byte[] encrypted=pendingExport;pendingExport=null;
            if(uri==null||encrypted==null){toast("Экспорт отменён");return;}
            new Thread(()->{
                boolean ok=false;
                try(OutputStream out=getContentResolver().openOutputStream(uri,"w")){
                    if(out==null)throw new IOException("No output");out.write(encrypted);out.flush();ok=true;
                }catch(Exception ignored){}
                final boolean finished=ok;
                runOnUiThread(()->{if(!destroyed)toast(finished?"Зашифрованная копия сохранена":"Не удалось записать копию");});
            },"vault-export").start();
        }else if(uri!=null){
            loadingImport=true;renderManager();
            final long ticket=importSerial;
            new Thread(()->{
                byte[] encrypted=null;
                try(InputStream in=getContentResolver().openInputStream(uri)){
                    if(in==null)throw new IOException("No input");
                    byte[] bytes=Vault.readLimited(in);Crypto.verify(bytes);encrypted=bytes;
                }catch(Exception ignored){}
                final byte[] ready=encrypted;
                runOnUiThread(()->{if(destroyed||!manager||importSerial!=ticket)return;
                    loadingImport=false;
                    if(ready==null){renderManager();toast("Неизвестный формат или файл слишком большой");return;}
                    pendingImport=ready;renderManager();toast("Разблокируйте хранилище и подтвердите импорт");
                });
            },"vault-import-read").start();
        }
    }
    private void importSelected(){
        if(vault==null||pendingImport==null)return;
        EditText master=input("Мастер-пароль импортируемой копии",true);
        AlertDialog d=new AlertDialog.Builder(this).setTitle("Импорт .rlv")
            .setMessage("Новые записи будут добавлены. При конфликте изменения не вносятся.")
            .setView(dialogField(master)).setNegativeButton("Отмена",null).setPositiveButton("Импорт",null).create();
        importDialog=d;
        d.setOnDismissListener(x->{master.setText("");if(importDialog==d)importDialog=null;});
        d.show();d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            char[] password=master.getText().toString().toCharArray();
            if(password.length==0||password.length>1024){Arrays.fill(password,'\0');toast("Проверьте мастер-пароль");return;}
            final byte[] encrypted=pendingImport;final long ticket=generation;
            d.dismiss();
            new Thread(()->{
                List<VaultEntry> decoded=null;
                try{decoded=Vault.decodeSnapshot(encrypted,password);}catch(Exception ignored){}finally{Arrays.fill(password,'\0');}
                final List<VaultEntry> incoming=decoded;
                runOnUiThread(()->{
                    if(destroyed||!manager||vault==null||generation!=ticket||pendingImport!=encrypted)return;
                    if(incoming==null){toast("Неверный мастер-пароль или повреждённый файл");return;}
                    try{int count=vault.merge(incoming);pendingImport=null;renderManager();toast("Импортировано новых записей: "+count);}
                    catch(IllegalStateException conflict){toast("Конфликт паролей: импорт отменён");}
                    catch(Exception e){toast("Не удалось сохранить импорт");}
                });
            },"vault-import-kdf").start();
        });
    }
    private AlertDialog secretDialog;
    private void showSecret(VaultEntry e){
        EditText value=input("Пароль",true);value.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);value.setText(e.password);value.setSelectAllOnFocus(true);
        AlertDialog d=new AlertDialog.Builder(this).setTitle(e.origin).setView(dialogField(value)).setPositiveButton("Закрыть",null).create();
        d.setOnDismissListener(x->{value.setText("");if(secretDialog==d)secretDialog=null;});secretDialog=d;d.show();d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);timer.postDelayed(()->{if(d.isShowing())d.dismiss();},20000);
    }
    private void confirmFill(VaultEntry e){
        new AlertDialog.Builder(this).setTitle("Заполнение пароля").setMessage("Заполнить форму на "+e.origin+"?").setNegativeButton("Отмена",null).setPositiveButton("Заполнить",(d,w)->fill(e)).show();
    }
    private void fill(VaultEntry e){
        Tab t=current();if(vault==null||!vault.entries.contains(e)||t.view==null||t.loading||t.failed||t.view.getCertificate()==null||!e.origin.equals(Navigation.origin(currentUrl()))||fillScript==null){toast("Откройте нужный HTTPS-сайт и дождитесь загрузки.");return;}
        String script=fillScript+"("+JSONObject.quote(e.origin)+","+JSONObject.quote(e.username)+","+JSONObject.quote(e.password)+")";
        WebView web=t.view;showBrowser();web.evaluateJavascript(script,r->toast("true".equals(r)?"Форма заполнена. Проверьте данные.":"Форма не подходит; используйте ручной ввод."));
    }
    @Override public void onBackPressed(){if(manager){showBrowser();return;}if(current().view!=null&&current().view.canGoBack()){current().view.goBack();return;}if(tabs.size()>1){closeTab(active);return;}super.onBackPressed();}
    @Override protected void onStop(){super.onStop();if(secretDialog!=null)secretDialog.dismiss();if(manager){lock();renderManager();}}
    @Override protected void onDestroy(){destroyed=true;pendingExport=null;pendingImport=null;lock();if(secretDialog!=null)secretDialog.dismiss();timer.removeCallbacksAndMessages(null);for(Tab t:tabs)dispose(t);super.onDestroy();}
}
