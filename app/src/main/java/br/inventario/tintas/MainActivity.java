package br.inventario.tintas;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.util.Base64;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONObject;
import org.vosk.Model;
import org.vosk.Recognizer;
import org.vosk.android.RecognitionListener;
import org.vosk.android.SpeechService;
import org.vosk.android.StorageService;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Locale;

/** Tela do inventário em WebView, com voz offline (Vosk) e fala do Android. */
public class MainActivity extends Activity implements RecognitionListener {
    private static final String ENDERECO = "https://app.inventario.local/";
    /** Palavras esperadas na pergunta atual; a tela atualiza a cada passo. */
    private String palavras = "[\"cabine\", \"estoque\", \"[unk]\"]";
    private boolean pausado;
    private int ultimoId;

    private WebView web;
    private Model modelo;
    private Recognizer reconhecedor;
    private SpeechService servico;
    private TextToSpeech fala;
    private boolean falaPronta, pedirEscuta;
    private ValueCallback<Uri[]> escolha;
    private byte[] paraSalvar;
    private int idSalvar;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        web = new WebView(this);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.addJavascriptInterface(new Ponte(), "Android");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                String url = r.getUrl().toString();
                if (!url.startsWith(ENDERECO)) return null;
                String nome = url.substring(ENDERECO.length());
                try {
                    String tipo = nome.endsWith(".js") ? "text/javascript" : "text/html";
                    return new WebResourceResponse(tipo, "utf-8", getAssets().open(nome));
                } catch (IOException e) {
                    return new WebResourceResponse("text/plain", "utf-8", new ByteArrayInputStream(new byte[0]));
                }
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                return true;
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (escolha != null) escolha.onReceiveValue(null);
                escolha = cb;
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                startActivityForResult(i, 2);
                return true;
            }
        });
        setContentView(web);

        fala = new TextToSpeech(this, estado -> {
            if (estado != TextToSpeech.SUCCESS) return;
            fala.setLanguage(new Locale("pt", "BR"));
            fala.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String id) { }
                @Override public void onDone(String id) { fimDaFala(id); }
                @Override public void onError(String id) { fimDaFala(id); }
            });
            falaPronta = true;
        });
        StorageService.unpack(this, "model-pt", "model",
                m -> {
                    modelo = m;
                    if (pedirEscuta) comecar();
                },
                erro -> js("__voz.state('idle','falha ao preparar a voz')"));
        web.loadUrl(ENDERECO + "index.html");
    }

    private void js(String codigo) {
        runOnUiThread(() -> web.evaluateJavascript(codigo, null));
    }

    private void fimDaFala(String id) {
        runOnUiThread(() -> {
            // fala já substituída por outra (QUEUE_FLUSH): ignora, senão o microfone acorda no meio da fala nova
            if (!id.equals(String.valueOf(ultimoId))) return;
            if (servico != null) {
                if (pausado) servico.reset();
                servico.setPause(false);
            }
            pausado = false;
            web.evaluateJavascript("__fim(" + id + ")", null);
        });
    }

    private void comecar() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1);
            return;
        }
        if (modelo == null) {
            pedirEscuta = true;
            return;
        }
        pedirEscuta = false;
        if (servico == null) {
            try {
                reconhecedor = new Recognizer(modelo, 16000.0f, palavras);
                servico = new SpeechService(reconhecedor, 16000.0f);
                servico.startListening(this);
                servico.setPause(pausado);
            } catch (IOException e) {
                encerrar();
                js("__voz.state('idle','upstream_error')");
                return;
            }
        }
        js("__voz.state('listening')");
    }

    private void encerrar() {
        if (servico != null) {
            servico.stop();
            servico.shutdown();
            servico = null;
        }
        if (reconhecedor != null) {
            reconhecedor.close();
            reconhecedor = null;
        }
    }

    private class Ponte {
        @JavascriptInterface
        public String ouvir() {
            runOnUiThread(MainActivity.this::comecar);
            return "";
        }

        @JavascriptInterface
        public void parar() {
            runOnUiThread(() -> {
                pedirEscuta = false;
                encerrar();
                js("__voz.state('idle','stopped')");
            });
        }

        @JavascriptInterface
        public void falar(String texto, int id, boolean pausar) {
            runOnUiThread(() -> {
                ultimoId = id;
                if (!falaPronta) {
                    fimDaFala(String.valueOf(id));
                    return;
                }
                pausado = pausar;
                if (servico != null) servico.setPause(pausar);
                fala.speak(texto, TextToSpeech.QUEUE_FLUSH, null, String.valueOf(id));
            });
        }

        @JavascriptInterface
        public void vocabulario(String lista) {
            runOnUiThread(() -> {
                if (lista.equals(palavras)) return;
                palavras = lista;
                if (servico == null) return;
                encerrar();
                comecar();
            });
        }

        @JavascriptInterface
        public void calar() {
            runOnUiThread(() -> {
                ultimoId = -1;
                pausado = false;
                if (fala != null) fala.stop();
                if (servico != null) servico.setPause(false);
            });
        }

        @JavascriptInterface
        public void salvar(String nome, String base64, int id) {
            runOnUiThread(() -> {
                paraSalvar = Base64.decode(base64, Base64.DEFAULT);
                idSalvar = id;
                Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType(nome.endsWith(".pdf") ? "application/pdf" : nome.endsWith(".csv") ? "text/csv" : "application/json");
                i.putExtra(Intent.EXTRA_TITLE, nome);
                startActivityForResult(i, 3);
            });
        }
    }

    @Override
    protected void onActivityResult(int pedido, int resultado, Intent dados) {
        Uri uri = resultado == RESULT_OK && dados != null ? dados.getData() : null;
        if (pedido == 2 && escolha != null) {
            escolha.onReceiveValue(uri == null ? null : new Uri[]{uri});
            escolha = null;
        } else if (pedido == 3) {
            boolean ok = false;
            if (uri != null && paraSalvar != null) {
                try (OutputStream saida = getContentResolver().openOutputStream(uri)) {
                    saida.write(paraSalvar);
                    ok = true;
                } catch (IOException e) {
                    ok = false;
                }
            }
            paraSalvar = null;
            js("__salvo(" + idSalvar + "," + ok + ")");
        }
    }

    @Override
    public void onRequestPermissionsResult(int codigo, String[] p, int[] r) {
        if (r.length > 0 && r[0] == PackageManager.PERMISSION_GRANTED) comecar();
        else js("__voz.state('idle','sem permissão de microfone')");
    }

    private String campo(String json, String nome) {
        try {
            return new JSONObject(json).optString(nome).replace("[unk]", "").trim();
        } catch (org.json.JSONException e) {
            return "";
        }
    }

    @Override
    public void onPartialResult(String json) {
        String t = campo(json, "partial");
        if (!t.isEmpty()) js("__voz.partial(" + JSONObject.quote(t) + ")");
    }

    @Override
    public void onResult(String json) {
        String t = campo(json, "text");
        if (t.isEmpty() && json.contains("[unk]")) js("window.__nao && __nao()");
        if (!t.isEmpty()) js("__voz.final(" + JSONObject.quote(t) + ")");
    }

    @Override public void onFinalResult(String json) { }
    @Override public void onTimeout() { }

    @Override
    public void onError(Exception e) {
        encerrar();
        js("__voz.state('idle','upstream_error')");
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (servico != null) {
            encerrar();
            js("__voz.state('idle','hidden')");
        }
    }

    @Override
    protected void onDestroy() {
        encerrar();
        if (fala != null) fala.shutdown();
        super.onDestroy();
    }
}
