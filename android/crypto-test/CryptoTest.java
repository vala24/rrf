package io.realism.lite;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

public final class CryptoTest {
    private static void require(boolean value,String what){if(!value)throw new AssertionError(what);}
    private static void rejection(byte[] file,byte[] key)throws Exception{boolean rejected=false;try{Crypto.open(file,key);}catch(Exception e){rejected=true;}require(rejected,"tampering or wrong key was accepted");}
    public static void main(String[] args)throws Exception{
        char[] master="correct horse moon bridge".toCharArray();
        byte[] salt=Crypto.random(16),key=Crypto.derive(master,salt);
        byte[] plain="[{\"origin\":\"https://example.com\",\"username\":\"test\",\"password\":\"sample-only-password\"}]".getBytes(StandardCharsets.UTF_8);
        byte[] file=Crypto.seal(plain,key,salt),file2=Crypto.seal(plain,key,salt);
        require(!Arrays.equals(file,file2),"nonce reuse");
        require(Arrays.equals(plain,Crypto.open(file,Crypto.derive(master,Crypto.salt(file)))),"roundtrip");
        rejection(file,Crypto.derive("wrong password".toCharArray(),salt));
        for(int pos:new int[]{0,8,24,file.length-1}){byte[] bad=file.clone();bad[pos]^=1;rejection(bad,key);}
        require("https://example.com".equals(Navigation.origin("https://EXAMPLE.com:443/a")),"normalized origin");
        require(!Navigation.origin("https://example.com:8443").equals(Navigation.origin("https://example.com")),"port isolation");
        require(Navigation.origin("http://example.com")==null,"http origin");
        require(Navigation.origin("https://example.com@evil.com")==null,"userinfo allowed");
        require(Navigation.destination("javascript:alert(1)")==null,"scheme");
        require(Navigation.destination("example.com").equals("https://example.com"),"address");
        require(Navigation.destination("привет мир").startsWith("https://duckduckgo.com/?q="),"search");
        require(Crypto.password().length()==24,"generator length");
        VaultEntry a=new VaultEntry("https://example.com","u","one"), b=new VaultEntry("https://example.net","u","two");
        List<VaultEntry> local=List.of(a);
        require(VaultEntry.merged(local,List.of(a,b)).size()==2,"duplicate or missing record");
        boolean conflict=false;
        try{VaultEntry.merged(local,List.of(b,new VaultEntry(a.origin,a.username,"changed")));}catch(IllegalStateException e){conflict=true;}
        require(conflict&&local.size()==1,"conflict policy");
        boolean duplicate=false;
        try{VaultEntry.merged(local,List.of(b,b));}catch(Exception e){duplicate=true;}
        require(duplicate,"duplicate file entries accepted");
        require(!VaultEntry.valid(new VaultEntry("http://example.com","u","p")),"invalid origin accepted");
        if(args.length>0)Files.write(Paths.get(args[0]),file);
        System.out.println("PASS: Java crypto, wrong-password rejection, authenticated header/ciphertext, navigation, generator, and snapshot merge policy");
    }
}
