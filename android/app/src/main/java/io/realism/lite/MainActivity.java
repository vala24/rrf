package io.realism.lite;

import android.app.*;
import android.content.*;
import android.graphics.Color;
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
    private Button back,forward,reload,tabsButton;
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
        WebView.setWebContentsDebuggingEnabled(false);
        vaultFile=new AtomicFile(new File(getFilesDir(),"passwords.rlv"));
        try(InputStream s=getAssets().open("fill.js")){ByteArrayOutputStream o=new ByteArrayOutputStream();byte[] buf=new byte[4096];int n;while((n=s.read(buf))!=-1)o.write(buf,0,n);fillScript=o.toString(StandardCharsets.UTF_8.name());}catch(Exception e){fillScript=null;}
        tabs.add(new Tab());makeBrowser();showBrowser();
    }
    private int dp(float n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private GradientDrawable bg(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
    private LinearLayout col(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private LinearLayout row(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.HORIZONTAL);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    private TextView label(String s,int size,int color){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);return t;}
    private Button button(String text,Runnable r){Button b=new Button(this);b.setText(text);b.setAllCaps(false);b.setTextColor(TEXT);b.setTextSize(13);b.setMinWidth(dp(44));b.setMinimumWidth(dp(44));b.setMinHeight(dp(44));b.setPadding(dp(9),dp(5),dp(9),dp(5));b.setBackground(bg(PANEL,8));b.setOnClickListener(v->r.run());return b;}
    private Button accent(String text,Runnable r){Button b=button(text,r);b.setBackground(bg(ACCENT,8));b.setTextColor(0xff15291f);return b;}
    private EditText input(String hint,boolean secret){EditText e=new EditText(this);e.setSingleLine(true);e.setTextColor(TEXT);e.setHintTextColor(MUTED);e.setHint(hint);e.setTextSize(15);e.setPadding(dp(12),dp(10),dp(12),dp(10));e.setBackground(bg(PANEL,8));e.setInputType(secret?InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD:InputType.TYPE_CLASS_TEXT);e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);return e;}
    private void add(LinearLayout l,View v){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.setMargins(0,dp(5),0,dp(5));l.addView(v,p);}
    private void gap(LinearLayout l,int n){View v=new View(this);l.addView(v,new LinearLayout.LayoutParams(dp(n),dp(n)));}
    private void toast(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
    private Tab current(){return tabs.get(active);}
    private String currentUrl(){return current().view==null?"":Objects.toString(current().view.getUrl(),"");}
    private void makeBrowser(){
        browserRoot=col();browserRoot.setBackgroundColor(BG);
        LinearLayout brand=row();brand.setPadding(dp(12),dp(4),dp(8),dp(4));
        TextView logo=label("realism.",22,ACCENT);logo.setTypeface(null,Typeface.BOLD);brand.addView(logo,new LinearLayout.LayoutParams(0,-2,1));
        tabsButton=button("1 вкладка",this::showTabs);brand.addView(tabsButton);gap(brand,5);brand.addView(button("+",this::newTab));gap(brand,5);brand.addView(button("Пароли",this::openManager));browserRoot.addView(brand);
        LinearLayout urlRow=row();urlRow.setPadding(dp(8),dp(2),dp(8),dp(5));scheme=label("",11,MUTED);urlRow.addView(scheme);gap(urlRow,4);address=input("Поиск или адрес",false);address.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);address.setImeOptions(EditorInfo.IME_ACTION_GO);
        urlRow.addView(address,new LinearLayout.LayoutParams(0,dp(46),1));gap(urlRow,5);urlRow.addView(accent("→",()->navigate(address.getText().toString())));browserRoot.addView(urlRow);
        address.setOnEditorActionListener((v,a,event)->{if(a==EditorInfo.IME_ACTION_GO||(event!=null&&event.getKeyCode()==KeyEvent.KEYCODE_ENTER&&event.getAction()==KeyEvent.ACTION_DOWN)){navigate(address.getText().toString());return true;}return false;});
        LinearLayout nav=row();nav.setPadding(dp(8),0,dp(8),dp(5));back=button("←",()->{if(current().view!=null)current().view.goBack();});forward=button("→",()->{if(current().view!=null)current().view.goForward();});reload=button("↻",()->{if(current().view!=null)current().view.reload();});nav.addView(back);gap(nav,5);nav.addView(forward);gap(nav,5);nav.addView(reload);gap(nav,5);nav.addView(button("Главная",()->{Tab t=current();dispose(t);t.title="Новая вкладка";showBrowser();}));browserRoot.addView(nav);
        content=new FrameLayout(this);content.setBackgroundColor(BG);browserRoot.addView(content,new LinearLayout.LayoutParams(-1,0,1));
    }
    private void hideKeyboard(){((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(address.getWindowToken(),0);address.clearFocus();}
    private void showBrowser(){
        manager=false;pendingImport=null;loadingImport=false;importSerial++;lock();
        if(browserRoot.getParent()!=null)((android.view.ViewGroup)browserRoot.getParent()).removeView(browserRoot);
        setContentView(browserRoot);content.removeAllViews();
        Tab t=current();
        if(t.view==null){
            LinearLayout home=col();home.setGravity(Gravity.CENTER);home.setPadding(dp(24),dp(20),dp(24),dp(20));
            TextView mark=label("r.",46,ACCENT);mark.setTypeface(null,Typeface.BOLD);mark.setGravity(Gravity.CENTER);add(home,mark);
            TextView title=label("Realism Lite",27,TEXT);title.setGravity(Gravity.CENTER);title.setTypeface(null,Typeface.BOLD);add(home,title);TextView subtitle=label("Браузер без лишнего",15,MUTED);subtitle.setGravity(Gravity.CENTER);add(home,subtitle);gap(home,18);
            EditText search=input("Введите запрос или адрес",false);search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);add(home,search);search.setOnEditorActionListener((v,a,event)->{if(a==EditorInfo.IME_ACTION_SEARCH){navigate(search.getText().toString());return true;}return false;});
            add(home,accent("Искать",()->navigate(search.getText().toString())));add(home,button("Wikipedia",()->navigate("https://www.wikipedia.org/")));add(home,button("DuckDuckGo",()->navigate("https://duckduckgo.com/")));
            content.addView(home,new FrameLayout.LayoutParams(-1,-1));
        }else{
            if(t.view.getParent()!=null)((android.view.ViewGroup)t.view.getParent()).removeView(t.view);
            content.addView(t.view,new FrameLayout.LayoutParams(-1,-1));t.view.onResume();
        }
        updateNav();
    }
    private void updateNav(){
        if(manager||destroyed)return;
        String u=currentUrl();if(!address.hasFocus())address.setText(u);
        scheme.setText(u.startsWith("https:")?"HTTPS":u.startsWith("http:")?"HTTP":"");
        back.setEnabled(current().view!=null&&current().view.canGoBack());forward.setEnabled(current().view!=null&&current().view.canGoForward());reload.setEnabled(current().view!=null);
        tabsButton.setText("Вкладки · "+tabs.size());
    }
    private void navigate(String raw){
        String url=Navigation.destination(raw);if(url==null){toast("Недопустимый адрес");return;}
        hideKeyboard();Tab t=current();if(t.view==null)t.view=createWeb(t);showBrowser();
        t.loading=true;t.failed=false;t.view.loadUrl(url);address.setText(url);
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
        LinearLayout list=col();list.setPadding(dp(12),dp(8),dp(12),dp(8));ScrollView sc=new ScrollView(this);sc.addView(list);
        AlertDialog d=new AlertDialog.Builder(this).setTitle("Открытые вкладки").setView(sc).setNegativeButton("Закрыть",null).setPositiveButton("Новая",(x,y)->newTab()).create();
        for(int i=0;i<tabs.size();i++){final int index=i;LinearLayout line=row();Button name=button((i==active?"● ":"")+tabs.get(i).title,()->{d.dismiss();active=index;showBrowser();});name.setSingleLine(true);line.addView(name,new LinearLayout.LayoutParams(0,-2,1));gap(line,5);line.addView(button("×",()->{d.dismiss();closeTab(index);showTabs();}));add(list,line);}
        d.show();
    }
    private void closeTab(int i){Tab t=tabs.remove(i);dispose(t);if(tabs.isEmpty())tabs.add(new Tab());if(i<active)active--;if(active>=tabs.size())active=tabs.size()-1;showBrowser();}
    private void dispose(Tab t){if(t.view!=null){if(t.view.getParent()!=null)((android.view.ViewGroup)t.view.getParent()).removeView(t.view);t.view.stopLoading();t.view.destroy();t.view=null;}}
    private void lock(){if(importDialog!=null)importDialog.dismiss();if(secretDialog!=null)secretDialog.dismiss();generation++;timer.removeCallbacks(idle);if(vault!=null){vault.close();vault=null;}}
    private void touch(){timer.removeCallbacks(idle);if(manager&&vault!=null)timer.postDelayed(idle,300000);}
    @Override public void onUserInteraction(){super.onUserInteraction();touch();}
    private void openManager(){hideKeyboard();manager=true;content.removeAllViews();renderManager();}
    private boolean exists(){return vaultFile.getBaseFile().exists()||new File(vaultFile.getBaseFile().getPath()+".bak").exists();}
    private void renderManager(){
        if(!manager||destroyed)return;touch();
        LinearLayout root=col();root.setBackgroundColor(BG);root.setPadding(dp(16),dp(8),dp(16),dp(16));ScrollView sc=new ScrollView(this);sc.addView(root);setContentView(sc);
        LinearLayout head=row();TextView title=label("Пароли",25,TEXT);title.setTypeface(null,Typeface.BOLD);head.addView(title,new LinearLayout.LayoutParams(0,-2,1));head.addView(button("Назад",this::showBrowser));add(root,head);
        add(root,label("Локальное зашифрованное хранилище",14,MUTED));
        if(vault==null){
            final boolean create=!exists();if(loadingImport)add(root,label("Читаем зашифрованный файл…",14,ACCENT));if(pendingImport!=null)add(root,label("Выбрана зашифрованная копия. После разблокировки подтвердите импорт.",14,ACCENT));add(root,label(create?"Создать мастер-пароль (не менее 12 символов). Восстановление невозможно.":"Введите мастер-пароль.",14,TEXT));
            EditText m=input("Мастер-пароль",true),confirm=input("Повторить мастер-пароль",true);add(root,m);if(create)add(root,confirm);
            Button open=accent(create?"Создать":"Разблокировать",()->{});
            open.setEnabled(!loadingImport);open.setOnClickListener(v->{String raw=m.getText().toString();
                if(raw.length()>1024||raw.isEmpty()||(create&&(raw.codePointCount(0,raw.length())<12||!raw.equals(confirm.getText().toString())))){toast("Проверьте мастер-пароль");return;}
                char[] secret=raw.toCharArray();m.setText("");confirm.setText("");open.setEnabled(false);final long ticket=++generation;
                new Thread(()->{Vault result=null;try{result=create?Vault.create(vaultFile,secret):Vault.open(vaultFile,secret);}catch(Exception ignored){}finally{Arrays.fill(secret,'\0');}
                    final Vault ready=result;runOnUiThread(()->{if(destroyed||!manager||generation!=ticket){if(ready!=null)ready.close();return;}if(ready==null){toast("Неверный пароль, повреждённый или недоступный файл");open.setEnabled(true);}else{vault=ready;renderManager();}});
                },"vault-kdf").start();
            });add(root,open);return;
        }
        add(root,button("Заблокировать",()->{lock();renderManager();}));gap(root,8);
        add(root,label("Перенос хранилища",18,TEXT));
        add(root,label("Зашифрованный файл .rlv. Импорт добавляет новые записи; при несовпадении паролей одной записи импорт останавливается.",13,MUTED));
        add(root,button("Экспорт .rlv",this::exportVault));
        add(root,button("Выбрать файл для импорта",this::chooseImport));
        if(pendingImport!=null){
            add(root,accent("Импортировать выбранную копию",this::importSelected));
            add(root,button("Отменить импорт",()->{pendingImport=null;renderManager();}));
        }
        gap(root,8);
        TextView addTitle=label("Добавить или обновить",18,TEXT);addTitle.setTypeface(null,Typeface.BOLD);add(root,addTitle);
        EditText site=input("https://example.com",false),user=input("Логин",false),pass=input("Пароль",true);
        String origin=Navigation.origin(currentUrl());if(origin!=null)site.setText(origin);
        add(root,site);add(root,user);add(root,pass);
        LinearLayout buttons=row();buttons.addView(button("Сгенерировать",()->{pass.setText(Crypto.password());pass.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);}),new LinearLayout.LayoutParams(0,-2,1));gap(buttons,5);
        buttons.addView(button("Показать / скрыть",()->{boolean hidden=(pass.getInputType()&InputType.TYPE_MASK_VARIATION)==InputType.TYPE_TEXT_VARIATION_PASSWORD;pass.setInputType(InputType.TYPE_CLASS_TEXT|(hidden?InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD:InputType.TYPE_TEXT_VARIATION_PASSWORD));}),new LinearLayout.LayoutParams(0,-2,1));add(root,buttons);
        add(root,accent("Сохранить",()->{if(vault==null)return;try{vault.save(site.getText().toString().trim(),user.getText().toString(),pass.getText().toString());pass.setText("");toast("Сохранено");renderManager();}catch(Exception e){toast("Укажите HTTPS-адрес, пароль и проверьте доступ к файлу");}}));
        gap(root,16);TextView listTitle=label("Сохранённые записи",18,TEXT);listTitle.setTypeface(null,Typeface.BOLD);add(root,listTitle);
        EditText filter=input("Поиск по сайту или логину",false);add(root,filter);LinearLayout list=col();add(root,list);
        Runnable update=()->{list.removeAllViews();if(vault==null)return;String q=filter.getText().toString().toLowerCase(Locale.ROOT);
            for(VaultEntry e:vault.entries){if(!(e.origin+" "+e.username).toLowerCase(Locale.ROOT).contains(q))continue;
                LinearLayout card=col();card.setPadding(dp(12),dp(10),dp(12),dp(10));card.setBackground(bg(PANEL,10));TextView t=label(e.origin,15,TEXT);t.setTypeface(null,Typeface.BOLD);add(card,t);add(card,label(e.username.isEmpty()?"Без логина":e.username,13,MUTED));
                if(e.origin.equals(Navigation.origin(currentUrl())))add(card,accent("Заполнить на сайте",()->confirmFill(e)));
                LinearLayout actions=row();actions.addView(button("Показать",()->showSecret(e)));gap(actions,4);actions.addView(button("Изменить",()->{site.setText(e.origin);user.setText(e.username);pass.setText(e.password);pass.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);sc.smoothScrollTo(0,0);}));gap(actions,4);actions.addView(button("Удалить",()->new AlertDialog.Builder(this).setMessage("Удалить запись?").setNegativeButton("Отмена",null).setPositiveButton("Удалить",(d,w)->{if(vault!=null)try{vault.delete(e);renderManager();toast("Удалено");}catch(Exception x){toast("Не удалось удалить");}}).show()));add(card,actions);add(list,card);}
            if(list.getChildCount()==0)add(list,label("Записей пока нет",14,MUTED));
        };filter.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int c,int f){}public void onTextChanged(CharSequence s,int a,int b,int c){update.run();}public void afterTextChanged(android.text.Editable e){}});update.run();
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
            .setView(master).setNegativeButton("Отмена",null).setPositiveButton("Импорт",null).create();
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
        AlertDialog d=new AlertDialog.Builder(this).setTitle(e.origin).setView(value).setPositiveButton("Закрыть",null).create();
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
