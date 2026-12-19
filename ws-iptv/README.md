# WS IPTV — v1

Player IPTV para Android TV / TV Box, padrão Xtream Codes
(servidor + usuário + senha).

## O que a v1 faz
- Login com servidor, usuário e senha (salvos só no aparelho)
- Categorias e canais ao vivo da lista
- Busca de canal e favoritos (tecla F no canal)
- Player tela cheia com troca de canal pelas setinhas
- Navegação pensada para controle remoto

## Como testar agora (navegador do computador ou da TV)
Sirva a pasta com qualquer servidor estático, ex.:
`python3 -m http.server 8080` dentro de `luna-tv/` e abra o endereço.
Observação: alguns servidores IPTV bloqueiam acesso pelo navegador
(CORS); no APK isso não acontece.

## Próximos passos
1. Empacotar como APK Android TV (WebView/Capacitor) e instalar na TV Box
2. Filmes e séries (VOD) com capas
3. Guia de programação (EPG)
4. Continuar assistindo
