// Liga a tela ao microfone, à fala e aos arquivos do Android.
(() => {
  const h = { partial: () => {}, final: () => {}, state: () => {} };
  let ativo = false, atual = null, seq = 0;
  const salvando = {};
  window.__voz = {
    partial: t => h.partial({ text: t }),
    final: t => h.final({ text: " " + t }),
    state: (state, reason) => { ativo = state === "listening"; h.state({ state, reason }); }
  };
  window.__fim = id => { if (atual && atual.id === id) { const u = atual.u; atual = null; u.onend && u.onend(); } };
  window.__salvo = (id, ok) => {
    const p = salvando[id]; delete salvando[id];
    if (p) ok ? p.ok({ status: "saved" }) : p.erro({ code: "declined" });
  };
  window.__nao = () => {
    const a = document.getElementById("aviso");
    if (a && !a.textContent) a.textContent = "Não reconheci a palavra. Primer: diga primeiro. Dark Gray: diga cinza escuro.";
  };
  window.SpeechSynthesisUtterance = function (t) { this.text = t; };
  Object.defineProperty(window, "speechSynthesis", { value: {
    cancel() { atual = null; Android.calar(); },
    speak(u) {
      atual = { u, id: ++seq };
      let fone = false;
      try { fone = !!JSON.parse(localStorage.getItem("inventario-v1") || "{}").fone; } catch (e) {}
      // sem fone, o microfone pausa enquanto o app fala (menos na lista de opções)
      // o microfone dorme enquanto o app fala (senão ele ouve a própria voz); sem fone, a lista é lida item a item com escuta no intervalo
      Android.falar(u.text, seq, !fone);
    }
  } });
  const dictation = {
    active: () => ativo,
    start: async () => { const erro = Android.ouvir(); if (erro) throw { code: erro }; },
    stop: async () => Android.parar(),
    onPartial: f => h.partial = f,
    onFinal: f => h.final = f,
    onState: f => h.state = f
  };
  const downloads = {
    save: ({ filename, data }) => new Promise((ok, erro) => {
      const id = ++seq, leitor = new FileReader();
      salvando[id] = { ok, erro };
      leitor.onload = () => Android.salvar(filename, String(leitor.result).split(",")[1] || "", id);
      leitor.readAsDataURL(data instanceof Blob ? data : new Blob([data]));
    })
  };
  window.claude = { use: async n => n === "dictation" ? dictation : n === "downloads" ? downloads : null };
})();
