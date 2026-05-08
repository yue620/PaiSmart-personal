package com.yizhaoqi.smartpai.service;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;

public class CryptoServiceTest {

    public static void main(String[] args) {
        String encodedKey = "X+zJUrQgrpGwmvZ7jarWu1iYMY8eG+zGEORva6EuSFE=";
        String plaintext = "sk-Ydv6TrQ7QAeJMxC57398E106E59847F581B83b2328DaD557";

        // DB values
        String dbCiphertext = "5RG+pk5z4Wy5wA1swtrNT6uCJKvdiHkdIs7pHlx8QGGb3fDiCNOciZxAqMZaRsZb+WC5iUdJxx3UhIAd42bN5a/zNQ==";
        String dbIv = "QHTGXXS66bgPwpBX";

        try {
            byte[] key = Base64.getDecoder().decode(encodedKey);
            System.out.println("Key length: " + key.length + " bytes");

            SecretKeySpec keySpec = new SecretKeySpec(key, "AES");

            // Test encrypt then decrypt
            SecureRandom random = new SecureRandom();
            byte[] iv = new byte[12];
            random.nextBytes(iv);

            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, keySpec, new GCMParameterSpec(128, iv));
            byte[] ciphertext = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));

            String ctB64 = Base64.getEncoder().encodeToString(ciphertext);
            String ivB64 = Base64.getEncoder().encodeToString(iv);

            System.out.println("Encrypted ciphertext: " + ctB64);
            System.out.println("Encrypted IV: " + ivB64);

            // Decrypt our own
            Cipher decipher = Cipher.getInstance("AES/GCM/NoPadding");
            decipher.init(Cipher.DECRYPT_MODE, keySpec, new GCMParameterSpec(128, iv));
            byte[] decrypted = decipher.doFinal(ciphertext);
            System.out.println("Self-decrypt OK: " + new String(decrypted, StandardCharsets.UTF_8));

            // Try decrypt DB value
            System.out.println("\n--- Decrypting DB value ---");
            byte[] dbCt = Base64.getDecoder().decode(dbCiphertext);
            byte[] dbIvBytes = Base64.getDecoder().decode(dbIv);
            System.out.println("DB ciphertext length: " + dbCt.length);
            System.out.println("DB IV length: " + dbIvBytes.length);

            Cipher dbCipher = Cipher.getInstance("AES/GCM/NoPadding");
            dbCipher.init(Cipher.DECRYPT_MODE, keySpec, new GCMParameterSpec(128, dbIvBytes));
            byte[] dbDecrypted = dbCipher.doFinal(dbCt);
            System.out.println("DB decrypt OK: " + new String(dbDecrypted, StandardCharsets.UTF_8));

        } catch (Exception e) {
            System.err.println("ERROR: " + e.getMessage());
            e.printStackTrace();
        }
    }
}