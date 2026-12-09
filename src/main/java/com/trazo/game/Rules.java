package com.trazo.game;
import java.util.Locale;
public final class Rules {
    private Rules() {}
    public static int points(long elapsed,long duration){
        if(duration<=0 || elapsed<0 || elapsed>=duration) return 0;
        return Math.max(100,(int)Math.round(1000.0-900.0*elapsed/duration));
    }
    public static String normalize(String s){return s.trim().toLowerCase(Locale.ROOT).replace('_',' ').replaceAll("\\s+"," ");}
    public static boolean correct(String target, String guess, double confidence) {
        return Double.isFinite(confidence)
                && confidence >= 0
                && confidence <= 1
                && normalize(target).equals(normalize(guess));
    }
    public static int bound(int n,int min,int max){return Math.max(min,Math.min(max,n));}
}
