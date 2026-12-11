package com.yamada.embypocket;

/** Offline contracts for the device-code URL that is shown as the TV QR payload. */
public final class TraktAuthUrlContract {
    private static int checks;
    private static void yes(boolean value,String label){checks++;if(!value)throw new AssertionError(label);}
    private static void reject(String value,String label){checks++;try{TraktAuthUrl.validate(value);throw new AssertionError(label);}catch(IllegalArgumentException expected){}}
    public static void main(String[] args){
        yes("https://trakt.tv/oauth/authorize".equals(TraktAuthUrl.validate("https://trakt.tv/oauth/authorize")),"official authorize URL retained");
        yes("https://auth.trakt.tv/oauth/authorize?device_code=opaque".equals(TraktAuthUrl.validate("https://auth.trakt.tv/oauth/authorize?device_code=opaque")),"official auth subdomain retained");
        reject("http://trakt.tv/oauth/authorize","plain HTTP rejected");
        reject("https://trakt.tv.evil.example/oauth/authorize","lookalike host rejected");
        reject("https://trakt.tv@evil.example/oauth/authorize","authority host confusion rejected");
        reject("https://trakt.tv:444/oauth/authorize","nonstandard port rejected");
        reject("https://trakt.tv/oauth/authorize#fragment","fragment rejected");
        System.out.println("Trakt URL contract passed: "+checks+" checks");
    }
}
