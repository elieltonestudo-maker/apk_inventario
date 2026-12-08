package br.inventario.testevoz;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONException;
import org.json.JSONObject;
import org.vosk.Model;
import org.vosk.Recognizer;
import org.vosk.android.RecognitionListener;
import org.vosk.android.SpeechService;
import org.vosk.android.StorageService;

import java.io.IOException;

/** Mede a voz offline, com o modelo de português embutido no app. */
public class MainActivity extends Activity implements RecognitionListener {
    /** Palavras do modo restrito: números, latas e comandos. */
    private static final String PALAVRAS = "[\"zero um uma dois duas três quatro cinco seis meia sete oito nove dez onze doze treze "
            + "catorze quatorze quinze dezesseis dezessete dezoito dezenove vinte trinta quarenta cinquenta sessenta setenta "
            + "oitenta noventa cem cento duzentos trezentos mil e vírgula meio ave barco casa dente eva granel litros "
            + "centímetros cabine estoque trocar local repetir medida tinta lata apagar último sim não finalizar opção\", \"[unk]\"]";

    private final StringBuilder resultados = new StringBuilder();
    private Model modelo;
    private Recognizer reconhecedor;
    private SpeechService servico;
    private boolean restrito = false;
    private int contador = 0;
    private TextView situacao, texto;
    private Button botao, modo;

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
        ajuda.setText("Ative o modo avião, toque em Ouvir e diga uma frase por vez:\n"
                + "\"três um seis nove dois seis\"\n\"dente\"\n\"vinte e um\"\n\"cabine três\"");
        tela.addView(ajuda);

        situacao = new TextView(this);
        situacao.setTextSize(18);
        situacao.setPadding(0, m, 0, m);
        situacao.setText("Preparando a voz...");
        tela.addView(situacao);

        botao = botao(tela, "Ouvir", v -> { if (servico != null) parar(); else comecar(); });
        botao.setEnabled(false);
        modo = botao(tela, "Modo: fala livre", v -> {
            parar();
            restrito = !restrito;
            modo.setText(restrito ? "Modo: palavras do inventário" : "Modo: fala livre");
            anotar("--- " + modo.getText() + " ---");
        });
        botao(tela, "Copiar resultado", v -> {
            ClipboardManager c = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            boolean aviao = Settings.Global.getInt(getContentResolver(), Settings.Global.AIRPLANE_MODE_ON, 0) != 0;
            c.setPrimaryClip(ClipData.newPlainText("teste de voz", Build.MANUFACTURER + " " + Build.MODEL
                    + ", Android " + Build.VERSION.RELEASE + "\nVoz embutida. Modo avião: "
                    + (aviao ? "ligado" : "desligado") + "\n" + resultados));
            situacao.setText("Resultado copiado. Cole na conversa.");
        });

        texto = new TextView(this);
        texto.setTextSize(20);
        texto.setTextIsSelectable(true);
        ScrollView rolagem = new ScrollView(this);
        rolagem.addView(texto);
        tela.addView(rolagem, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(tela);

        StorageService.unpack(this, "model-pt", "model",
                m2 -> {
                    modelo = m2;
                    botao.setEnabled(true);
                    situacao.setText("Pronto. Toque em Ouvir.");
                },
                erro -> situacao.setText("Falha ao preparar a voz: " + erro.getMessage()));
    }

    private Button botao(LinearLayout pai, String nome, View.OnClickListener acao) {
        Button b = new Button(this);
        b.setText(nome);
        b.setAllCaps(false);
        b.setTextSize(18);
        b.setOnClickListener(acao);
        pai.addView(b);
        return b;
    }

    private void comecar() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1);
            return;
        }
        try {
            reconhecedor = restrito ? new Recognizer(modelo, 16000.0f, PALAVRAS) : new Recognizer(modelo, 16000.0f);
            servico = new SpeechService(reconhecedor, 16000.0f);
            servico.startListening(this);
            botao.setText("Parar");
            situacao.setText("Pode falar");
        } catch (IOException e) {
            situacao.setText("Falha no microfone: " + e.getMessage());
            parar();
        }
    }

    private void parar() {
        if (servico != null) {
            servico.stop();
            servico.shutdown();
            servico = null;
        }
        if (reconhecedor != null) {
            reconhecedor.close();
            reconhecedor = null;
        }
        if (botao != null) botao.setText("Ouvir");
    }

    private String campo(String json, String nome) {
        try {
            return new JSONObject(json).optString(nome);
        } catch (JSONException e) {
            return "";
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

    @Override
    public void onPartialResult(String json) {
        String t = campo(json, "partial");
        if (!t.isEmpty()) situacao.setText("Ouvindo: " + t);
    }

    @Override
    public void onResult(String json) {
        String t = campo(json, "text");
        if (!t.isEmpty()) {
            anotar((++contador) + ") " + t);
            situacao.setText("Pode falar");
        }
    }

    @Override public void onFinalResult(String json) { }
    @Override public void onTimeout() { }

    @Override
    public void onError(Exception e) {
        anotar("ERRO: " + e.getMessage());
        parar();
    }

    @Override
    protected void onStop() {
        super.onStop();
        parar();
    }
}
