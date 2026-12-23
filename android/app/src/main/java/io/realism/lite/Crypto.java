package io.realism.lite;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/** No Android dependencies: the authenticated byte format can be tested on a JDK. */
final class Crypto {
    static final byte[] MAGIC="RLMVLT01".getBytes(StandardCharsets.US_ASCII);
    static final int HEADER=36, MAX=8*1024*1024, ITERATIONS=600_000;
    static final SecureRandom RANDOM=new SecureRandom();
    static byte[] random(int n){byte[] b=new byte[n];RANDOM.nextBytes(b);return b;}
    static byte[] derive(char[] password,byte[] salt)throws Exception{
        PBEKeySpec spec=new PBEKeySpec(password,salt,ITERATIONS,256);
        try{return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();}
        finally{spec.clearPassword();}
    }
    static byte[] salt(byte[] file)throws Exception{
        verify(file);return Arrays.copyOfRange(file,8,24);
    }
    static void verify(byte[] file)throws Exception{
        if(file.length<HEADER+16||file.length>MAX||!Arrays.equals(Arrays.copyOfRange(file,0,8),MAGIC))throw new Exception("Invalid vault");
    }
    static byte[] seal(byte[] plain,byte[] key,byte[] salt)throws Exception{
        byte[] nonce=random(12);
        byte[] header=ByteBuffer.allocate(HEADER).put(MAGIC).put(salt).put(nonce).array();
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,nonce));
        c.updateAAD(header);byte[] encrypted=c.doFinal(plain);
        if(HEADER+encrypted.length>MAX)throw new Exception("Vault too large");
        return ByteBuffer.allocate(HEADER+encrypted.length).put(header).put(encrypted).array();
    }
    static byte[] open(byte[] file,byte[] key)throws Exception{
        verify(file);
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,Arrays.copyOfRange(file,24,36)));
        c.updateAAD(Arrays.copyOfRange(file,0,HEADER));return c.doFinal(file,HEADER,file.length-HEADER);
    }
    static String password(){
        final String alphabet="ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789!@#$%_-+=";
        StringBuilder s=new StringBuilder();for(int i=0;i<24;i++)s.append(alphabet.charAt(RANDOM.nextInt(alphabet.length())));return s.toString();
    }
}
