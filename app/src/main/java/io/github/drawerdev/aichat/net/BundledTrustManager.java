package io.github.drawerdev.aichat.net;

import android.content.Context;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

/**
 * Composite X509TrustManager combining the device's system TrustStore
 * and the bundled assets/cacerts.pem TrustStore.
 * A certificate chain is trusted if either TrustManager validates it.
 */
public final class BundledTrustManager implements X509TrustManager {
    private static final String ASSET_CACERTS = "cacerts.pem";
    private static final String BEGIN_CERT = "-----BEGIN CERTIFICATE-----";
    private static final String END_CERT = "-----END CERTIFICATE-----";

    private final X509TrustManager systemTrustManager;
    private final X509TrustManager bundledTrustManager;
    // Built lazily: getAcceptedIssuers() on Android 4.x opens and parses every system CA file,
    // which froze startup for about 20 seconds on one phone.
    private volatile X509Certificate[] acceptedIssuers;

    BundledTrustManager(X509TrustManager systemTrustManager, X509TrustManager bundledTrustManager) {
        this.systemTrustManager = systemTrustManager;
        this.bundledTrustManager = bundledTrustManager;
    }

    public static BundledTrustManager create(Context context) {
        X509TrustManager sysTm = initSystemTrustManager();
        X509TrustManager bundledTm = context != null ? initBundledTrustManager(context) : null;
        return new BundledTrustManager(sysTm, bundledTm);
    }

    private static X509TrustManager initSystemTrustManager() {
        try {
            TrustManagerFactory tmf = TrustManagerFactory.getInstance(
                    TrustManagerFactory.getDefaultAlgorithm());
            tmf.init((KeyStore) null);
            return findX509TrustManager(tmf.getTrustManagers());
        } catch (Exception e) {
            return null;
        }
    }

    private static X509TrustManager initBundledTrustManager(Context context) {
        InputStream is = null;
        BufferedReader reader = null;
        try {
            is = context.getAssets().open(ASSET_CACERTS);
            reader = new BufferedReader(new InputStreamReader(is, "UTF-8"));
            CertificateFactory cf = CertificateFactory.getInstance("X.509");
            KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
            ks.load(null, null);

            StringBuilder pemBlock = null;
            int index = 0;
            String line;
            while ((line = reader.readLine()) != null) {
                String trimmed = line.trim();
                if (BEGIN_CERT.equals(trimmed)) {
                    pemBlock = new StringBuilder();
                    pemBlock.append(trimmed).append('\n');
                } else if (pemBlock != null) {
                    pemBlock.append(trimmed).append('\n');
                    if (END_CERT.equals(trimmed)) {
                        try {
                            byte[] certBytes = pemBlock.toString().getBytes("UTF-8");
                            Certificate cert = cf.generateCertificate(new ByteArrayInputStream(certBytes));
                            if (cert instanceof X509Certificate) {
                                ks.setCertificateEntry("bundled_ca_" + index, cert);
                                index++;
                            }
                        } catch (Exception ignored) {
                            // Skip malformed certificate entry without aborting the rest
                        }
                        pemBlock = null;
                    }
                }
            }

            if (index == 0) {
                return null;
            }
            TrustManagerFactory tmf = TrustManagerFactory.getInstance(
                    TrustManagerFactory.getDefaultAlgorithm());
            tmf.init(ks);
            return findX509TrustManager(tmf.getTrustManagers());
        } catch (Exception e) {
            return null;
        } finally {
            if (reader != null) {
                try {
                    reader.close();
                } catch (IOException ignored) {}
            } else if (is != null) {
                try {
                    is.close();
                } catch (IOException ignored) {}
            }
        }
    }

    private static X509TrustManager findX509TrustManager(TrustManager[] managers) {
        if (managers == null) {
            return null;
        }
        for (int i = 0; i < managers.length; i++) {
            if (managers[i] instanceof X509TrustManager) {
                return (X509TrustManager) managers[i];
            }
        }
        return null;
    }

    private static X509Certificate[] mergeAcceptedIssuers(X509TrustManager sys, X509TrustManager bundled) {
        List<X509Certificate> merged = new ArrayList<X509Certificate>();
        if (sys != null) {
            X509Certificate[] certs = sys.getAcceptedIssuers();
            if (certs != null) {
                merged.addAll(Arrays.asList(certs));
            }
        }
        if (bundled != null) {
            X509Certificate[] certs = bundled.getAcceptedIssuers();
            if (certs != null) {
                merged.addAll(Arrays.asList(certs));
            }
        }
        return merged.toArray(new X509Certificate[merged.size()]);
    }

    @Override
    public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
        if (systemTrustManager != null) {
            try {
                systemTrustManager.checkClientTrusted(chain, authType);
                return;
            } catch (CertificateException sysEx) {
                if (bundledTrustManager != null) {
                    try {
                        bundledTrustManager.checkClientTrusted(chain, authType);
                        return;
                    } catch (CertificateException bundledEx) {
                        throw sysEx;
                    }
                }
                throw sysEx;
            }
        }
        if (bundledTrustManager != null) {
            bundledTrustManager.checkClientTrusted(chain, authType);
            return;
        }
        throw new CertificateException("No X509TrustManager available");
    }

    @Override
    public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
        if (systemTrustManager != null) {
            try {
                systemTrustManager.checkServerTrusted(chain, authType);
                return;
            } catch (CertificateException sysEx) {
                if (bundledTrustManager != null) {
                    try {
                        bundledTrustManager.checkServerTrusted(chain, authType);
                        return;
                    } catch (CertificateException bundledEx) {
                        throw sysEx;
                    }
                }
                throw sysEx;
            }
        }
        if (bundledTrustManager != null) {
            bundledTrustManager.checkServerTrusted(chain, authType);
            return;
        }
        throw new CertificateException("No X509TrustManager available");
    }

    @Override
    public X509Certificate[] getAcceptedIssuers() {
        X509Certificate[] result = acceptedIssuers;
        if (result == null) {
            synchronized (this) {
                result = acceptedIssuers;
                if (result == null) {
                    result = mergeAcceptedIssuers(systemTrustManager, bundledTrustManager);
                    acceptedIssuers = result;
                }
            }
        }
        return result.clone();
    }
}
