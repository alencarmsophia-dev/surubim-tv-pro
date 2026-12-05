package app.surubim.tv;

import android.graphics.Bitmap;

/**
 * Ponte oficial para telas de login/ativacao (LoginActivity):
 * delega diretamente para o QrBitmapHelper (Nivel H, marfim/dourado + simbolo S oficial sem circulo).
 */
public class QrCode {
    public static Bitmap renderBitmap(String text, int sizePx) {
        return QrBitmapHelper.render(text, sizePx);
    }
}
