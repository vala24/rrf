package io.realism.lite;

import android.util.AtomicFile;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

final class Vault implements AutoCloseable {
    final AtomicFile file; final byte[] key,salt;
    final List<VaultEntry> entries=new ArrayList<>();
    private Vault(AtomicFile f,byte[] k,byte[] s){file=f;key=k;salt=s;}

    static Vault create(AtomicFile f,char[] password)throws Exception{
        if(Character.codePointCount(password,0,password.length)<12)throw new Exception("Master password too short");
        if(f.getBaseFile().exists()||new File(f.getBaseFile().getPath()+".bak").exists())throw new Exception("Vault exists");
        byte[] salt=Crypto.random(16),key=Crypto.derive(password,salt);Vault v=new Vault(f,key,salt);
        try{v.write(v.entries);return v;}catch(Exception e){v.close();throw e;}
    }
    static byte[] readLimited(InputStream in)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        byte[] buf=new byte[8192];int n;
        while((n=in.read(buf))!=-1){if(out.size()+n>Crypto.MAX)throw new IOException("Too large");out.write(buf,0,n);}
        return out.toByteArray();
    }
    private static List<VaultEntry> decode(byte[] bytes,byte[] key)throws Exception{
        byte[] plain=Crypto.open(bytes,key);
        try{
            JSONArray array=new JSONArray(new String(plain,StandardCharsets.UTF_8));
            if(array.length()>10000)throw new Exception("Too many entries");
            List<VaultEntry> result=new ArrayList<>();
            for(int i=0;i<array.length();i++){
                JSONObject j=array.getJSONObject(i);
                Object o=j.get("origin"),u=j.get("username"),p=j.get("password");
                if(!(o instanceof String)||!(u instanceof String)||!(p instanceof String))throw new Exception("Bad entry");
                result.add(new VaultEntry((String)o,(String)u,(String)p));
            }
            VaultEntry.validate(result);return result;
        }finally{Arrays.fill(plain,(byte)0);}
    }
    static List<VaultEntry> decodeSnapshot(byte[] bytes,char[] master)throws Exception{
        if(master.length==0||master.length>1024)throw new Exception("Bad password length");
        byte[] secret=Crypto.derive(master,Crypto.salt(bytes));
        try{return decode(bytes,secret);}finally{Arrays.fill(secret,(byte)0);}
    }
    static Vault open(AtomicFile f,char[] password)throws Exception{
        byte[] bytes;
        try(FileInputStream in=f.openRead()){bytes=readLimited(in);}
        byte[] salt=Crypto.salt(bytes),key=Crypto.derive(password,salt);
        Vault v=new Vault(f,key,salt);
        try{v.entries.addAll(decode(bytes,key));return v;}
        catch(Exception e){v.close();throw e;}
    }
    void save(String site,String user,String password)throws Exception{
        String origin=Navigation.origin(site);
        VaultEntry entry=new VaultEntry(origin==null?"":origin,user,password);
        if(!VaultEntry.valid(entry))throw new Exception("Invalid entry");
        List<VaultEntry> next=new ArrayList<>(entries);
        next.removeIf(e->e.origin.equals(origin)&&e.username.equals(user));
        next.add(entry);
        write(next);entries.clear();entries.addAll(next);
    }
    void delete(VaultEntry target)throws Exception{
        List<VaultEntry> next=new ArrayList<>(entries);
        if(!next.remove(target))return;
        write(next);entries.clear();entries.addAll(next);
    }
    int merge(List<VaultEntry> incoming)throws Exception{
        List<VaultEntry> next=VaultEntry.merged(entries,incoming);int added=next.size()-entries.size();
        if(added>0){write(next);entries.clear();entries.addAll(next);}
        return added;
    }
    byte[] exportSnapshot()throws Exception{return encode(entries);}
    private byte[] encode(List<VaultEntry> all)throws Exception{
        VaultEntry.validate(all);
        JSONArray array=new JSONArray();for(VaultEntry e:all)array.put(new JSONObject().put("origin",e.origin).put("username",e.username).put("password",e.password));
        byte[] plain=array.toString().getBytes(StandardCharsets.UTF_8);
        try{return Crypto.seal(plain,key,salt);}finally{Arrays.fill(plain,(byte)0);}
    }
    private void write(List<VaultEntry> all)throws Exception{
        byte[] cipher=encode(all);
        FileOutputStream out=null;
        try{out=file.startWrite();out.write(cipher);file.finishWrite(out);}catch(Exception e){if(out!=null)file.failWrite(out);throw e;}
    }
    @Override public void close(){Arrays.fill(key,(byte)0);entries.clear();}
}
