package io.realism.lite;

import android.util.AtomicFile;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

final class Vault implements AutoCloseable {
    static final class Entry {
        final String origin,username,password;
        Entry(String o,String u,String p){origin=o;username=u;password=p;}
        JSONObject json()throws JSONException{return new JSONObject().put("origin",origin).put("username",username).put("password",password);}
    }
    final AtomicFile file; final byte[] key,salt;
    final List<Entry> entries=new ArrayList<>();
    private Vault(AtomicFile f,byte[] k,byte[] s){file=f;key=k;salt=s;}
    static Vault create(AtomicFile f,char[] password)throws Exception{
        if(password.length<12)throw new Exception("Master password too short");
        if(f.getBaseFile().exists()||new File(f.getBaseFile().getPath()+".bak").exists())throw new Exception("Vault exists");
        byte[] salt=Crypto.random(16),key=Crypto.derive(password,salt);Vault v=new Vault(f,key,salt);
        try{v.write(v.entries);return v;}catch(Exception e){v.close();throw e;}
    }
    static Vault open(AtomicFile f,char[] password)throws Exception{
        byte[] bytes;
        try(FileInputStream in=f.openRead(); ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1){if(out.size()+n>Crypto.MAX)throw new IOException("Too large");out.write(buf,0,n);}bytes=out.toByteArray();
        }
        byte[] salt=Crypto.salt(bytes),key=Crypto.derive(password,salt),plain=null;
        Vault v=new Vault(f,key,salt);
        try{plain=Crypto.open(bytes,key);JSONArray array=new JSONArray(new String(plain,StandardCharsets.UTF_8));
            if(array.length()>10000)throw new Exception("Too many entries");
            for(int i=0;i<array.length();i++){JSONObject j=array.getJSONObject(i);String o=j.getString("origin"),u=j.getString("username"),p=j.getString("password");
                if(!o.equals(Navigation.origin(o))||p.isEmpty()||p.length()>16384||u.length()>4096)throw new Exception("Bad entry");v.entries.add(new Entry(o,u,p));}
            return v;
        }catch(Exception e){v.close();throw e;}finally{if(plain!=null)Arrays.fill(plain,(byte)0);}
    }
    void save(String site,String user,String password)throws Exception{
        String origin=Navigation.origin(site);
        if(origin==null||password.isEmpty()||password.length()>16384||user.length()>4096)throw new Exception("Invalid entry");
        List<Entry> next=new ArrayList<>(entries);
        next.removeIf(e->e.origin.equals(origin)&&e.username.equals(user));
        next.add(new Entry(origin,user,password));
        if(next.size()>10000)throw new Exception("Too many entries");
        write(next);entries.clear();entries.addAll(next);
    }
    void delete(Entry target)throws Exception{
        List<Entry> next=new ArrayList<>(entries);
        if(!next.remove(target))return;
        write(next);entries.clear();entries.addAll(next);
    }
    private void write(List<Entry> all)throws Exception{
        JSONArray array=new JSONArray();for(Entry e:all)array.put(e.json());
        byte[] plain=array.toString().getBytes(StandardCharsets.UTF_8),cipher;
        try{cipher=Crypto.seal(plain,key,salt);}finally{Arrays.fill(plain,(byte)0);}
        FileOutputStream out=null;
        try{out=file.startWrite();out.write(cipher);file.finishWrite(out);}catch(Exception e){if(out!=null)file.failWrite(out);throw e;}
    }
    @Override public void close(){Arrays.fill(key,(byte)0);entries.clear();}
}
