package com.yamada.embypocket;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.common.HybridBinarizer;

/** Offline QR payload contract: scan the rendered matrix back and reject untrusted URLs. */
public final class TraktQrCodeContract {
    private static int checks;
    private static void yes(boolean value,String label){checks++;if(!value)throw new AssertionError(label);}
    public static void main(String[] args)throws Exception {
        String expected="https://trakt.tv/oauth/authorize?device_code=TV-CODE";
        boolean[][] matrix=TraktQrCode.encode(expected,256);int size=matrix.length;int[] pixels=new int[size*size];
        for(int y=0;y<size;y++)for(int x=0;x<size;x++)pixels[y*size+x]=matrix[y][x]?0xff000000:0xffffffff;
        String decoded=new MultiFormatReader().decode(new BinaryBitmap(new HybridBinarizer(new RGBLuminanceSource(size,size,pixels)))).getText();
        yes(size==256,"matrix dimensions");yes(expected.equals(decoded),"QR decodes to exact verification URL");
        try{TraktQrCode.encode("http://evil.example/oauth",64);throw new AssertionError("unsafe URL rejected");}catch(IllegalArgumentException expectedFailure){checks++;}
        try{TraktQrCode.encode("https://trakt.tv.evil.example/oauth",64);throw new AssertionError("lookalike URL rejected");}catch(IllegalArgumentException expectedFailure){checks++;}
        System.out.println("Trakt QR contract passed: "+checks+" checks");
    }
}
