#![cfg_attr(all(target_os="windows",not(debug_assertions)), windows_subsystem="windows")]
mod navigation;
mod vault;
use serde::{Deserialize, Serialize};
use serde_json::json;
use std::{borrow::Cow, fs, path::PathBuf, time::{Duration, Instant}};
use tao::{event::{Event, WindowEvent}, event_loop::{ControlFlow, EventLoopBuilder, EventLoopProxy}, window::{Window, WindowBuilder}};
use wry::{WebView, WebViewBuilder, WebContext, Rect, NewWindowResponse, PageLoadEvent, PermissionResponse, dpi::{LogicalPosition, LogicalSize}, http::Response};
use zeroize::Zeroizing;
use fs2::FileExt;
use vault::{Entry, Vault};
#[cfg(target_os="linux")]
use {gtk::prelude::*, tao::platform::unix::WindowExtUnix, wry::WebViewBuilderExtUnix};

const TOP:f64=102.0;
const MAX_TABS:usize=16;
const LOCK_TIME:Duration=Duration::from_secs(300);
const UI:&str="realism://localhost/";
const HTML:&[u8]=include_bytes!("../assets/chrome.html");
const FILL:&str=include_str!("../assets/fill.js");

#[derive(Deserialize)]
struct Message {
    op:String, #[serde(default)] index:usize, #[serde(default)] value:String,
    #[serde(default)] site:String, #[serde(default)] username:String, #[serde(default)] password:String,
}
enum UserEvent { Ui(Message), Loaded(u64,String,bool), Title(u64,String), FillResult(String), DownloadBlocked }
struct Host {
    window:Window,
    #[cfg(target_os="linux")] fixed:gtk::Fixed,
}
impl Host {
    fn build<'a>(&'a self, builder:WebViewBuilder<'a>)->wry::Result<WebView>{
        #[cfg(target_os="linux")] {builder.build_gtk(&self.fixed)}
        #[cfg(not(target_os="linux"))] {builder.build_as_child(&self.window)}
    }
    fn rect(&self, top:f64, full:bool)->Rect {
        let size=self.window.inner_size().to_logical::<f64>(self.window.scale_factor());
        let h=if full {size.height-top} else {TOP};
        Rect{position:LogicalPosition::new(0.0,top).into(),size:LogicalSize::new(size.width.max(1.0),h.max(1.0)).into()}
    }
}
struct Tab {id:u64, title:String, url:String, view:Option<WebView>, loading:bool}
impl Tab {fn home(id:u64)->Self {Self{id,title:"Новая вкладка".into(),url:String::new(),view:None,loading:false}}}
struct App {
    // Drop views before their contexts and native parent.
    tabs:Vec<Tab>, chrome:WebView, context:WebContext, _chrome_context:WebContext, host:Host,
    active:usize, last_id:u64, manager:bool, vault:Option<Vault>, vault_path:PathBuf,
    touched:Instant, proxy:EventLoopProxy<UserEvent>, _instance:fs::File,
}
fn ui_url(s:&str)->bool {
    matches!(s,"realism://localhost/"|"realism://localhost"|"http://realism.localhost/"|"http://realism.localhost")
}
fn allowed_page(s:&str)->bool {navigation::allowed(s) && !ui_url(s)}
fn setup_data()->Result<(PathBuf,fs::File),Box<dyn std::error::Error>>{
    let data=directories::ProjectDirs::from("io","Realism","RealismLite").ok_or("Нет папки профиля")?.data_local_dir().to_path_buf();
    fs::create_dir_all(&data)?;
    #[cfg(unix)] {use std::os::unix::fs::PermissionsExt;fs::set_permissions(&data,fs::Permissions::from_mode(0o700))?;}
    let lock=fs::OpenOptions::new().create(true).read(true).write(true).truncate(false).open(data.join("instance.lock"))?;
    FileExt::try_lock_exclusive(&lock).map_err(|_|"Realism Lite уже запущен или профиль заблокирован")?;
    Ok((data,lock))
}
impl App {
    fn js(&self, function:&str, arg:serde_json::Value){let _=self.chrome.evaluate_script(&format!("window.{function}({arg})"));}
    fn notice(&self,s:&str){self.js("notice",json!(s))}
    fn active_view(&self)->Option<&WebView>{self.tabs[self.active].view.as_ref()}
    fn active_url(&self)->String{self.active_view().and_then(|v|v.url().ok()).filter(|s|allowed_page(s)).unwrap_or_else(||self.tabs[self.active].url.clone())}
    fn current_origin(&self)->Option<String>{self.active_view().and_then(|v|v.url().ok()).and_then(|s|navigation::origin(&s))}
    fn layout(&self){
        let page=self.tabs[self.active].view.is_some()&&!self.manager;
        for (i,t) in self.tabs.iter().enumerate(){if let Some(v)=&t.view{let _=v.set_visible(page&&i==self.active);let _=v.set_bounds(self.host.rect(TOP,true));}}
        let _=self.chrome.set_bounds(self.host.rect(0.,!page));
    }
    fn state(&self){
        #[derive(Serialize)] struct Public<'a>{index:usize,origin:&'a str,username:&'a str}
        let entries:Vec<Public>=self.vault.as_ref().filter(|_|self.manager).map(|v|v.entries.iter().enumerate().map(|(index,e)|Public{index,origin:&e.origin,username:&e.username}).collect()).unwrap_or_default();
        let tabs:Vec<_>=self.tabs.iter().map(|t|json!({"title":t.title})).collect();
        let mode=if self.manager{"vault"}else if self.active_view().is_some(){"page"}else{"home"};
        let (back,forward)=self.active_view().map(|v|(v.can_go_back().unwrap_or(false),v.can_go_forward().unwrap_or(false))).unwrap_or_default();
        self.js("receive",json!({"tabs":tabs,"active":self.active,"mode":mode,"url":self.active_url(),"back":back,"forward":forward,"exists":self.vault_path.exists(),"unlocked":self.vault.is_some()&&self.manager,"origin":self.current_origin(),"entries":entries}));
    }
    fn close_manager(&mut self){self.manager=false;self.vault=None;}
    fn refresh(&self){self.layout();self.state()}
    fn navigate(&mut self,raw:&str){
        let Some(url)=navigation::destination(raw).filter(|s|allowed_page(s)) else{self.notice("Недопустимый адрес");return};
        self.close_manager();
        if let Some(view)=self.active_view(){if view.load_url(&url).is_err(){self.notice("Не удалось открыть адрес");return}}
        else {
            let id=self.tabs[self.active].id;
            let load=self.proxy.clone();let title=self.proxy.clone();let dl=self.proxy.clone();
            let builder=WebViewBuilder::new_with_web_context(&mut self.context)
                .with_url(&url).with_bounds(self.host.rect(TOP,true)).with_visible(false)
                .with_devtools(false).with_general_autofill_enabled(false).with_navigation_handler(|s|allowed_page(&s))
                .with_permission_handler(|_|PermissionResponse::Deny)
                .with_new_window_req_handler(|_,_|NewWindowResponse::Deny)
                .with_download_started_handler(move|_,_|{let _=dl.send_event(UserEvent::DownloadBlocked);false})
                .with_on_page_load_handler(move|event,url|{let _=load.send_event(UserEvent::Loaded(id,url,matches!(event,PageLoadEvent::Started)));})
                .with_document_title_changed_handler(move|s|{let _=title.send_event(UserEvent::Title(id,s));});
            match self.host.build(builder){Ok(view)=>self.tabs[self.active].view=Some(view),Err(_)=>{self.notice("Ошибка веб-движка. Проверьте системные зависимости.");self.refresh();return}}
        }
        let tab=&mut self.tabs[self.active];tab.url=url;tab.loading=true;tab.title="Загрузка…".into();
        self.refresh()
    }
    fn new_tab(&mut self){if self.tabs.len()>=MAX_TABS{self.notice("Достигнут лимит вкладок");return}self.close_manager();self.last_id+=1;self.tabs.push(Tab::home(self.last_id));self.active=self.tabs.len()-1;self.refresh();}
    fn close_tab(&mut self,index:usize){if index>=self.tabs.len(){return}self.close_manager();self.tabs.remove(index);if self.tabs.is_empty(){self.last_id+=1;self.tabs.push(Tab::home(self.last_id));self.active=0}else if index<self.active{self.active-=1}else if self.active>=self.tabs.len(){self.active=self.tabs.len()-1}self.refresh()}
    /// Trusted native file chooser. The external WebViews never get file access.
    fn choose_snapshot(&self, save: bool) -> Option<PathBuf> {
        #[cfg(target_os="windows")] {
            let dialog=rfd::FileDialog::new().add_filter("Realism vault", &["rlv"]);
            if save {dialog.set_file_name("realism-backup.rlv").save_file()} else {dialog.pick_file()}
        }
        #[cfg(target_os="linux")] {
            let window=self.host.window.gtk_window();
            let action=if save {gtk::FileChooserAction::Save} else {gtk::FileChooserAction::Open};
            let dialog=gtk::FileChooserDialog::new(Some(if save {"Экспорт хранилища"} else {"Импорт хранилища"}),Some(window),action);
            dialog.add_buttons(&[("Отмена",gtk::ResponseType::Cancel),("Выбрать",gtk::ResponseType::Accept)]);
            let filter=gtk::FileFilter::new();filter.set_name(Some("Realism (*.rlv)"));filter.add_pattern("*.rlv");dialog.add_filter(&filter);
            if save {dialog.set_current_name("realism-backup.rlv");}
            let result=if dialog.run()==gtk::ResponseType::Accept {dialog.filename()} else {None};
            dialog.close();
            result
        }
    }
    fn handle(&mut self,m:Message){
        self.touched=Instant::now();
        match m.op.as_str(){
            "ready"=>self.refresh(),
            "navigate"=>self.navigate(&m.value),
            "newTab"=>self.new_tab(),
            "closeTab"=>self.close_tab(m.index),
            "select"=>{if m.index<self.tabs.len(){self.close_manager();self.active=m.index;self.refresh()}},
            "home"=>{self.close_manager();self.last_id+=1;self.tabs[self.active]=Tab::home(self.last_id);self.refresh()},
            "back"|"forward"|"reload"=>{self.close_manager();if let Some(v)=self.active_view(){let _=match m.op.as_str(){"back"=>v.go_back(),"forward"=>v.go_forward(),_=>v.reload()};}self.refresh()},
            "vault"=>{self.manager=true;self.refresh()},
            "closeVault"=>{self.close_manager();self.refresh()},
            "lock"=>{self.vault=None;self.refresh()},
            "unlock" if self.manager=>{let master=Zeroizing::new(m.value);if master.len()>4096{self.notice("Слишком длинный мастер-пароль");return}let res=if self.vault_path.exists(){Vault::open(&self.vault_path,&master)}else{Vault::create(&self.vault_path,&master)};match res{Ok(v)=>{self.vault=Some(v);self.state()},Err(e)=>self.notice(&e)}},
            "save" if self.manager=>{if let Some(v)=&mut self.vault{let res=Entry::new(&m.site,m.username,m.password).and_then(|e|v.upsert(e));match res{Ok(())=>{self.js("saved",json!(null));self.state();self.notice("Запись сохранена")},Err(e)=>self.notice(&e)}}},
            "remove" if self.manager=>{if let Some(v)=&mut self.vault{match v.remove(m.index){Ok(())=>{self.js("saved",json!(null));self.state();self.notice("Запись удалена")},Err(e)=>self.notice(&e)}}},
            "reveal"|"edit" if self.manager=>{if let Some(e)=self.vault.as_ref().and_then(|v|v.entries.get(m.index)){if m.op=="reveal"{self.js("reveal",json!(e.password))}else{self.js("editEntry",json!(e))}}},
            "generate" if self.manager&&self.vault.is_some()=>self.js("generated",json!(vault::generate())),
            "exportVault" if self.manager&&self.vault.is_some()=>{
                if let Some(path)=self.choose_snapshot(true) {
                    if self.touched.elapsed()>=LOCK_TIME {self.vault=None;self.refresh();return;}
                    let result=self.vault.as_ref().unwrap().export(&path);
                    match result {Ok(())=>self.notice("Зашифрованная копия сохранена"),Err(e)=>self.notice(&e)}
                }
            },
            "importVault" if self.manager&&self.vault.is_some()=>{
                let master=Zeroizing::new(m.value);
                if let Some(path)=self.choose_snapshot(false) {
                    if self.touched.elapsed()>=LOCK_TIME {self.vault=None;self.refresh();return;}
                    let result=vault::read_limited(&path).and_then(|bytes|self.vault.as_mut().unwrap().merge_snapshot(&bytes,&master));
                    match result {Ok(n)=>{self.state();self.notice(&format!("Импортировано новых записей: {n}"))},Err(e)=>self.notice(&e)}
                }
            },
            "fill" if self.manager=>self.fill(m.index),
            _=>{}
        }
    }
    fn fill(&mut self,index:usize){
        let Some(entry)=self.vault.as_ref().and_then(|v|v.entries.get(index)) else{return};
        if self.tabs[self.active].loading || self.current_origin().as_ref()!=Some(&entry.origin){self.notice("Откройте нужный HTTPS-сайт и дождитесь загрузки.");return}
        let script=Zeroizing::new(format!("{FILL}({},{},{})",json!(entry.origin),json!(entry.username),json!(entry.password)));
        let proxy=self.proxy.clone();
        let result=self.active_view().map(|v|v.evaluate_script_with_callback(&script,move|r|{let _=proxy.send_event(UserEvent::FillResult(r));}));
        if matches!(result,Some(Ok(()))){self.close_manager();self.refresh()}else{self.notice("Не удалось заполнить форму")}
    }
    fn event(&mut self,e:UserEvent){
        match e {
            UserEvent::Ui(m)=>self.handle(m),
            UserEvent::Loaded(id,url,loading)=>{if let Some(t)=self.tabs.iter_mut().find(|t|t.id==id){if allowed_page(&url){t.url=url;}t.loading=loading;}self.state()},
            UserEvent::Title(id,s)=>{if let Some(t)=self.tabs.iter_mut().find(|t|t.id==id){t.title=s.chars().take(100).collect()}self.state()},
            UserEvent::FillResult(r)=>{self.notice(if r=="true"{"Форма заполнена. Проверьте данные перед отправкой."}else{"Форма не подходит; используйте ручной ввод."})},
            UserEvent::DownloadBlocked=>self.notice("Загрузки файлов в этой версии отключены")
        }
    }
    fn tick(&mut self){
        if self.vault.is_some()&&self.touched.elapsed()>=LOCK_TIME{self.vault=None;self.refresh();self.notice("Хранилище заблокировано")}
        let current=self.active_url();
        if current!=self.tabs[self.active].url{self.tabs[self.active].url=current;self.state()}
    }
}
fn run()->Result<(),Box<dyn std::error::Error>>{
    let (data,instance)=setup_data()?;
    let events=EventLoopBuilder::<UserEvent>::with_user_event().build();
    let proxy=events.create_proxy();let ipc=proxy.clone();
    let window=WindowBuilder::new().with_title("Realism Lite").with_inner_size(LogicalSize::new(1180.,780.)).with_min_inner_size(LogicalSize::new(580.,410.)).build(&events)?;
    #[cfg(target_os="linux")] let fixed={let f=gtk::Fixed::new();window.default_vbox().ok_or("Нет GTK-контейнера")?.pack_start(&f,true,true,0);f.show_all();f};
    let host=Host{window,#[cfg(target_os="linux")]fixed};
    let mut chrome_context=WebContext::new(Some(data.join("ui-profile")));
    let chrome=host.build(WebViewBuilder::new_with_web_context(&mut chrome_context)
        .with_custom_protocol("realism".into(),|_,req|{
            let ok=req.uri().path()=="/" && req.method()==wry::http::Method::GET;
            Response::builder().status(if ok{200}else{404}).header("Content-Type","text/html; charset=utf-8")
                .header("Cache-Control","no-store").header("Content-Security-Policy","default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; frame-ancestors 'none'; frame-src 'none'; form-action 'none'; base-uri 'none'; connect-src 'none'")
                .body(if ok{Cow::Borrowed(HTML)}else{Cow::Borrowed(&[][..])}).unwrap()
        })
        .with_url(UI).with_hotkeys_zoom(false).with_bounds(host.rect(0.,true)).with_devtools(false).with_general_autofill_enabled(false)
        .with_navigation_handler(|s|ui_url(&s)).with_new_window_req_handler(|_,_|NewWindowResponse::Deny).with_permission_handler(|_|PermissionResponse::Deny)
        .with_download_started_handler(|_,_|false).with_drag_drop_handler(|_|true)
        .with_ipc_handler(move|req|{if ui_url(&req.uri().to_string())&&req.body().len()<65536{if let Ok(m)=serde_json::from_str::<Message>(req.body()){let _=ipc.send_event(UserEvent::Ui(m));}}}))?;
    let mut app=App{tabs:vec![Tab::home(1)],chrome,context:WebContext::new(Some(data.join("web-profile"))),_chrome_context:chrome_context,host,active:0,last_id:1,manager:false,vault:None,vault_path:data.join("passwords.rlv"),touched:Instant::now(),proxy,_instance:instance};
    let mut next=Instant::now()+Duration::from_secs(1);
    events.run(move|e,_,flow|{
        *flow=ControlFlow::WaitUntil(next);
        match e {
            Event::UserEvent(e)=>app.event(e),
            Event::WindowEvent{event:WindowEvent::CloseRequested,..}=>{app.vault=None;*flow=ControlFlow::ExitWithCode(0);return},
            Event::WindowEvent{event:WindowEvent::Resized(_)|WindowEvent::ScaleFactorChanged{..},..}=>app.layout(),
            _=>{}
        }
        if Instant::now()>=next{app.tick();next=Instant::now()+Duration::from_secs(1);*flow=ControlFlow::WaitUntil(next);}
    })
}
fn main(){if let Err(e)=run(){eprintln!("Realism Lite: {e}");std::process::exit(1)}}
