package io.realism.lite;

import java.nio.charset.StandardCharsets;
import java.util.*;

/** Shared merge policy, independent of Android APIs, directly testable on a JDK. */
final class VaultEntry {
    final String origin,username,password;
    VaultEntry(String o,String u,String p){origin=o;username=u;password=p;}
    static boolean valid(VaultEntry e){
        return e.origin!=null&&e.username!=null&&e.password!=null&&
            e.origin.equals(Navigation.origin(e.origin))&&!e.password.isEmpty()&&
            e.password.getBytes(StandardCharsets.UTF_8).length<=16384&&e.username.getBytes(StandardCharsets.UTF_8).length<=4096;
    }
    static void validate(List<VaultEntry> all)throws Exception{
        if(all.size()>10000)throw new Exception("Too many entries");
        Set<List<String>> seen=new HashSet<>();
        for(VaultEntry e:all)if(!valid(e)||!seen.add(Arrays.asList(e.origin,e.username)))throw new Exception("Bad or duplicate entry");
    }
    static List<VaultEntry> merged(List<VaultEntry> local,List<VaultEntry> incoming)throws Exception{
        validate(local);validate(incoming);
        Map<List<String>,VaultEntry> index=new HashMap<>();
        for(VaultEntry e:local)index.put(Arrays.asList(e.origin,e.username),e);
        List<VaultEntry> next=new ArrayList<>(local);
        for(VaultEntry e:incoming){
            VaultEntry existing=index.get(Arrays.asList(e.origin,e.username));
            if(existing==null)next.add(e);
            else if(!existing.password.equals(e.password))throw new IllegalStateException("Conflict");
        }
        validate(next);return next;
    }
}
