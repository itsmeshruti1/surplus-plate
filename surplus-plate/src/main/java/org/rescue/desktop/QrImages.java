package org.rescue.desktop;

import com.google.zxing.*;
import com.google.zxing.client.j2se.*;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.*;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

final class QrImages {
    private QrImages() {}
    static BufferedImage encode(String pass) throws WriterException {
        return MatrixToImageWriter.toBufferedImage(new QRCodeWriter().encode(pass,BarcodeFormat.QR_CODE,250,250));
    }
    static String scan(File image) throws Exception {
        BufferedImage pixels = ImageIO.read(image);
        if (pixels==null) throw new PortalClient.Failure("badQr");
        var bitmap = new BinaryBitmap(new HybridBinarizer(new BufferedImageLuminanceSource(pixels)));
        return new QRCodeReader().decode(bitmap).getText();
    }
}
