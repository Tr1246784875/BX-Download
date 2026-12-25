package com.bxdownload.cloud;

import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * UC 网盘适配器：接口和夸克同源（pc-api.uc.cn/1/clouddrive），
 * 只是 pr=UCBrowser、UA 换成 uc-cloud-drive，并且下载接口要多带一个 ut 参数。
 * ut = Base64( 0x35E9 + AES-CBC( key="2106f55fd41e800c", iv=key, PKCS7(utdid) ) )，utdid 为 24 个字符的设备标识。
 */
public class UcDrive extends QuarkDrive {
    // 协议常量（不是账号凭据）：MD5("C88EAC2B-F07C-4FE2-ABDF-C8F049C46C7B") 的前 16 位十六进制。
    private static final byte[] UC_KEY = "2106f55fd41e800c".getBytes(StandardCharsets.US_ASCII);
    private static final int UC_TOKEN_TAG = 13801; // 0x35E9

    @Override
    protected String apiBase() {
        return "https://pc-api.uc.cn/1/clouddrive";
    }

    @Override
    protected String pr() {
        return "UCBrowser";
    }

    @Override
    protected String referer() {
        return "https://drive.uc.cn";
    }

    @Override
    protected String ua() {
        return UA_UC;
    }

    @Override
    protected String extraDownloadQuery() throws Exception {
        return "ut=" + enc(ucDownloadToken(CloudAccounts.ucUtdid()));
    }

    @Override
    public String id() {
        return "uc";
    }

    @Override
    public String title() {
        return "UC网盘";
    }

    @Override
    public int accent() {
        return 0xFFFF8A1F;
    }

    @Override
    public String loginUrl() {
        return "https://drive.uc.cn/";
    }

    @Override
    public String cookieUrl() {
        return "https://drive.uc.cn";
    }

    @Override
    public String[] loginMarkers() {
        return new String[]{"__puus=", "__pus="};
    }

    @Override
    public int defaultConnections() {
        return 16;
    }

    /** 生成随机 utdid（18 字节 → Base64 后正好 24 个字符）。 */
    public static String newUtdid() {
        byte[] b = new byte[18];
        new SecureRandom().nextBytes(b);
        return Base64.encodeToString(b, Base64.NO_WRAP);
    }

    /** 计算 UC 下载接口的 ut 参数。 */
    public static String ucDownloadToken(String utdid) throws Exception {
        if (utdid == null || utdid.length() != 24) throw new IllegalArgumentException("UC utdid 必须是 24 个字符");
        byte[] plain = utdid.getBytes(StandardCharsets.UTF_8);
        int pad = 16 - (plain.length % 16);
        byte[] padded = new byte[plain.length + pad];
        System.arraycopy(plain, 0, padded, 0, plain.length);
        for (int i = plain.length; i < padded.length; i++) padded[i] = (byte) pad;
        Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(UC_KEY, "AES"), new IvParameterSpec(UC_KEY));
        byte[] ct = cipher.doFinal(padded);
        byte[] out = new byte[2 + ct.length];
        out[0] = (byte) ((UC_TOKEN_TAG >> 8) & 0xFF);
        out[1] = (byte) (UC_TOKEN_TAG & 0xFF);
        System.arraycopy(ct, 0, out, 2, ct.length);
        return Base64.encodeToString(out, Base64.NO_WRAP);
    }
}