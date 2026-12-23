package io.realism.lite;
import java.net.URI;
import java.net.URLEncoder;
import java.util.Locale;
final class Navigation {
    static boolean allowed(String s){
        try {
            URI u=new URI(s);return (("https".equalsIgnoreCase(u.getScheme())||"http".equalsIgnoreCase(u.getScheme()))&&u.getHost()!=null&&u.getRawUserInfo()==null&&u.getPort()<=65535);
        }catch(Exception e){return false;}
    }
    static String origin(String s){
        if(!allowed(s))return null;
        try {
            URI u=new URI(s);if(!"https".equalsIgnoreCase(u.getScheme()))return null;
            String h=u.getHost().toLowerCase(Locale.ROOT);
            int p=u.getPort();return "https://"+h+(p!=-1&&p!=443?":"+p:"");
        }catch(Exception e){return null;}
    }
    static String destination(String input){
        String s=input.trim();if(s.isEmpty()||s.length()>8192)return null;
        if(allowed(s))return s;
        String lower=s.toLowerCase(Locale.ROOT);
        if(s.contains("://")||lower.startsWith("javascript:")||lower.startsWith("data:")||lower.startsWith("file:"))return null;
        if(!s.matches(".*\\s.*")&&(s.contains(".")||s.startsWith("localhost")||s.startsWith("["))&&allowed("https://"+s))return "https://"+s;
        try { return "https://duckduckgo.com/?q="+URLEncoder.encode(s,"UTF-8"); } catch (java.io.UnsupportedEncodingException impossible) { throw new AssertionError(impossible); }
    }
}
