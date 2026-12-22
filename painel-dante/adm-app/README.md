# Painel adm — APK de celular (Painel do Dante)

Preparado na madrugada de 22/12/2026, **sem compilar** (regra do Wellington:
hoje não compila nada). Decisão dele: "o painel ADM vai nascer APK", com
atalho pra ligar pra ele, configurações no painel (volume da campainha,
papel de parede da TV) e rádio pelo painel.

## O que é

- WebView local com cópia do painel web aprovado ("WS e fofo",
  `~/workspace/mini-apps/adm/index.html` — o publicado **não** foi alterado),
  adaptada pro app: fora manifest/service worker/card "instalar", dentro
  card **Ligar pra mim** (Início), card **Papel de parede da TV** (Mais) e
  campo **Meu número** nas Configurações.
- Ponte nativa mínima `window.PainelAdm`: `ligar`/`abrirDiscador`
  (ACTION_DIAL, sem permissão CALL_PHONE), `salvarNumero`/`obterNumero`
  (SharedPreferences, só no aparelho — nenhum número embutido) e `vibrar`.
- Seletor de foto funcionando (`onShowFileChooser`) pra foto temporária e
  papel de parede.
- Gradle espelhando o launcher: AGP 8.5.2, compileSdk/targetSdk 34,
  minSdk 21, Java 17, zero dependência. Adaptado pra celular: portrait,
  sem leanback/HOME, `applicationId br.com.paineldante.adm`,
  versionName 1.0 (versionCode 1). Ícone WS de verdade (PNG nas pastas
  mipmap + adaptive icon), reaproveitado de `mini-apps/adm/icone-512.png`,
  sem `.b64`. Permissões só INTERNET, ACCESS_NETWORK_STATE e VIBRATE.

## Como compilar amanhã

Mesma toolchain do launcher (JDK 17 + Android SDK 34 + Gradle; o projeto,
igual ao do launcher, não tem wrapper):

```bash
cd ~/workspace/painel-dante/adm-app
gradle assembleDebug
# APK em app/build/outputs/apk/debug/app-debug.apk
```

Instalar no celular dele (USB com depuração, ou mandar o APK e tocar nele):

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## O que testar no celular dele

1. Abre direto no painel (sem barra de navegador), portrait, ícone WS e
   nome na tela inicial.
2. Status da TV em tempo real no Início (Realtime de dentro do WebView
   local — é o teste mais importante do `file://` + https).
3. Campainha e notinha chegando na TV; vibração curta ao enviar.
4. Mais → Configurações: digitar o número dele, salvar, fechar e reabrir
   o app (número continua), Início → **Ligar pra mim** abre o discador já
   com o número (sem pedir permissão de ligação).
5. Rádio: lista carrega (catálogo no GitHub Pages) e o comando sai —
   a TV executar a troca é da compilação do launcher.
6. Foto temporária e papel de parede: o seletor de imagem abre, a prévia
   aparece; o envio hoje deve mostrar a mensagem honesta de "ainda não
   liberado" (backend abaixo), sem travar nem dizer que enviou.
7. Voltar do Android não fecha o app à toa; girar a tela não recarrega.

## Pendências de backend (não mexidas aqui)

- Edge Function `comando-tv` ainda **não aceita** `papel_parede`
  (aceita campainha, recado, nota, radio, abrir_app, foto). Liberar o tipo
  + TV aplicar o papel (e voltar ao padrão com `acao:'padrao'`).
- Bucket `fotos-tv-temporarias` é privado: upload com a chave pública
  (foto e papel) pode ser recusado. Definir fluxo (policy própria ou
  upload via Edge Function) e registro em `fotos_temporarias_tv`;
  papel de parede **não** deve expirar em 1 dia como foto temporária —
  decidir onde ele mora e a limpeza do papel anterior.
- Se o upload do papel subir mas o comando for recusado, sobra arquivo
  órfão no bucket: incluir na limpeza automática.
- TV executar radio/abrir_app/foto/volume do painel: já era pendência da
  compilação do launcher (Realtime no lugar do polling).

## Decisões que faltam com o Wellington (antes de compilar)

- Número do atalho "Ligar pra mim": ele digita no app (nada embutido) —
  confirmar se é o número dele mesmo e se o atalho fica no Início.
- Nome do app na tela inicial: hoje "Painel do Dante" (provisório).
- Ícone: hoje o WS do painel web; confirmar se quer esse ou a Luna
  (como no launcher da TV).
- `applicationId br.com.paineldante.adm`: confirmar (trocar depois de
  instalar vira outro app).
