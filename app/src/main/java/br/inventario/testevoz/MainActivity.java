package br.inventario.testevoz;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;

/** Mede se o reconhecimento de voz do aparelho funciona sem internet. */
public class MainActivity extends Activity implements RecognitionListener {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final StringBuilder resultados = new StringBuilder();
    private final Runnable reiniciar = this::escutar;
    private SpeechRecognizer voz;
    private boolean ligado = false;
    private boolean noAparelho = false;
    private int contador = 0;
    private TextView situacao, texto;
    private Button botao, baixar;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        LinearLayout tela = new LinearLayout(this);
        tela.setOrientation(LinearLayout.VERTICAL);
        int m = (int) (16 * getResources().getDisplayMetrics().density);
        tela.setPadding(m, m, m, m);

        TextView ajuda = new TextView(this);
        ajuda.setTextSize(16);
        ajuda.setText("1. Ative o modo avião.\n2. Toque em Ouvir.\n3. Diga uma frase por vez:\n"
                + "   \"123456, dente, 21\"\n   \"Diablo Red, barco, 12 e meio\"\n   \"cabine três\"");
        tela.addView(ajuda);

        situacao = new TextView(this);
        situacao.setTextSize(18);
        situacao.setPadding(0, m, 0, m);
        tela.addView(situacao);

        botao = botao(tela, "Ouvir", v -> { if (ligado) parar("Parado"); else comecar(); });
        baixar = botao(tela, "Baixar português offline", v -> baixarIdioma());
        baixar.setVisibility(View.GONE);
        botao(tela, "Copiar resultado", v -> {
            ClipboardManager c = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            c.setPrimaryClip(ClipData.newPlainText("teste de voz", cabecalho() + resultados));
            situacao.setText("Resultado copiado. Cole na conversa.");
        });

        texto = new TextView(this);
        texto.setTextSize(20);
        texto.setTextIsSelectable(true);
        ScrollView rolagem = new ScrollView(this);
        rolagem.addView(texto);
        tela.addView(rolagem, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(tela);

        noAparelho = Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(this);
        situacao.setText(modoAviao() ? "Modo avião ligado" : "Atenção: ligue o modo avião");
    }

    private Button botao(LinearLayout pai, String nome, View.OnClickListener acao) {
        Button b = new Button(this);
        b.setText(nome);
        b.setTextSize(18);
        b.setOnClickListener(acao);
        pai.addView(b);
        return b;
    }

    private boolean modoAviao() {
        return Settings.Global.getInt(getContentResolver(), Settings.Global.AIRPLANE_MODE_ON, 0) != 0;
    }

    private String cabecalho() {
        return Build.MANUFACTURER + " " + Build.MODEL + ", Android " + Build.VERSION.RELEASE
                + "\nReconhecimento no aparelho: " + (noAparelho ? "sim" : "não confirmado")
                + "\nModo avião: " + (modoAviao() ? "ligado" : "desligado") + "\n";
    }

    private Intent pedido() {
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR");
        i.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true);
        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        return i;
    }

    private void comecar() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1);
            return;
        }
        if (!noAparelho && !SpeechRecognizer.isRecognitionAvailable(this)) {
            situacao.setText("Este aparelho não tem reconhecimento de voz instalado.");
            return;
        }
        if (voz == null) {
            voz = noAparelho && Build.VERSION.SDK_INT >= 31
                    ? SpeechRecognizer.createOnDeviceSpeechRecognizer(this)
                    : SpeechRecognizer.createSpeechRecognizer(this);
            voz.setRecognitionListener(this);
        }
        ligado = true;
        botao.setText("Parar");
        escutar();
    }

    private void escutar() {
        if (ligado && voz != null) voz.startListening(pedido());
    }

    private void depois() {
        handler.removeCallbacks(reiniciar);
        if (ligado) handler.postDelayed(reiniciar, 500);
    }

    private void parar(String motivo) {
        ligado = false;
        handler.removeCallbacks(reiniciar);
        if (voz != null) voz.cancel();
        botao.setText("Ouvir");
        situacao.setText(motivo);
    }

    private void baixarIdioma() {
        if (Build.VERSION.SDK_INT >= 33 && voz != null) {
            voz.triggerModelDownload(pedido());
            situacao.setText("Pedido de download enviado. Desligue o modo avião, aguarde alguns minutos e teste de novo.");
        }
    }

    private void anotar(String linha) {
        resultados.append(linha).append('\n');
        texto.setText(resultados);
    }

    @Override
    public void onRequestPermissionsResult(int codigo, String[] p, int[] r) {
        if (r.length > 0 && r[0] == PackageManager.PERMISSION_GRANTED) comecar();
        else situacao.setText("Sem permissão para usar o microfone.");
    }

    @Override public void onReadyForSpeech(Bundle b) { situacao.setText("Pode falar"); }
    @Override public void onBeginningOfSpeech() { situacao.setText("Ouvindo..."); }
    @Override public void onEndOfSpeech() { situacao.setText("Entendendo..."); }
    @Override public void onRmsChanged(float v) { }
    @Override public void onBufferReceived(byte[] b) { }
    @Override public void onEvent(int t, Bundle b) { }

    @Override
    public void onPartialResults(Bundle b) {
        ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        if (r != null && !r.isEmpty() && !r.get(0).isEmpty()) situacao.setText("Ouvindo: " + r.get(0));
    }

    @Override
    public void onResults(Bundle b) {
        ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        if (r != null && !r.isEmpty()) anotar((++contador) + ") " + r.get(0));
        depois();
    }

    @Override
    public void onError(int erro) {
        if (!ligado) return;
        // 6 e 7: silêncio ou nada reconhecido; 8: ocupado. Continua ouvindo.
        if (erro == 6 || erro == 7 || erro == 8) { depois(); return; }
        String motivo;
        if (erro == 1 || erro == 2 || erro == 4) motivo = "o reconhecimento pediu internet";
        else if (erro == 3) motivo = "falha no microfone";
        else if (erro == 9) motivo = "sem permissão de microfone";
        else if (erro == 12) motivo = "português não é aceito neste modo";
        else if (erro == 13) {
            motivo = "falta baixar o português offline";
            if (Build.VERSION.SDK_INT >= 33) baixar.setVisibility(View.VISIBLE);
        } else motivo = "falha no reconhecimento";
        anotar("ERRO " + erro + ": " + motivo);
        parar("Parou: " + motivo);
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (ligado) parar("Parado");
    }

    @Override
    protected void onDestroy() {
        if (voz != null) voz.destroy();
        super.onDestroy();
    }
}
