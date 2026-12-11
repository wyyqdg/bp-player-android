package com.yamada.embypocket;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.MultiFormatWriter;
import com.google.zxing.common.BitMatrix;

/** Pure QR payload encoder, separated so the device-code link can be tested offline. */
final class TraktQrCode {
    static boolean[][] encode(String verificationUrl,int size) throws Exception {
        String safe=TraktAuthUrl.validate(verificationUrl);
        BitMatrix matrix=new MultiFormatWriter().encode(safe,BarcodeFormat.QR_CODE,size,size);
        boolean[][] pixels=new boolean[matrix.getHeight()][matrix.getWidth()];
        for(int y=0;y<matrix.getHeight();y++)for(int x=0;x<matrix.getWidth();x++)pixels[y][x]=matrix.get(x,y);
        return pixels;
    }
    private TraktQrCode(){}
}
