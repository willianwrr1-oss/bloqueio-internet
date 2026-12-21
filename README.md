# NetBloq Pro

Aplicativo Android que corta o acesso à internet de apps específicos e, ao mesmo tempo, pode criptografar todo o resto por um túnel WireGuard. Sem root.

- **Pacote:** `com.willian.netbloq`
- **Compatibilidade:** Android 10 ou superior (minSdk 29, targetSdk 34)
- **Linguagem:** Kotlin + Jetpack Compose (Material 3), tema claro e noturno
- **Criptografia:** WireGuard em espaço de usuário (BLAKE2s, ChaCha20-Poly1305, X25519) sobre o BouncyCastle
- **Desenvolvedor:** Willian R Rocha

## O que o app faz

| Recurso | Detalhe |
|---|---|
| Bloqueio por app | Lista todos os apps instalados que pedem internet, com busca e filtros |
| Wi-Fi e dados separados | Cada app pode ficar sem internet só no Wi-Fi, só nos dados móveis ou nos dois |
| Dois modos | **Bloquear marcados** (lista negra) ou **Liberar só marcados** (lista branca; apps novos já nascem bloqueados) |
| Contador | Quantas tentativas de conexão foram barradas e quais apps mais tentaram |
| Atalho | Botão nas configurações rápidas para ligar e desligar |
| Ligar com o celular | Religa sozinho depois de reiniciar |
| Backup | Exporta e importa a configuração em arquivo `.json` |
| Visual | Claro, noturno ou do sistema; cores do papel de parede (Android 12+) |
| Túnel criptografado | Importa um `.conf` do WireGuard e cifra a internet de **todos os apps** ou **só dos escolhidos** (cadeado na lista) |
| Bloquear + criptografar | Os dois juntos na mesma VPN: apps bloqueados são descartados, os demais vão cifrados. Se o túnel cair, nada sai sem criptografia |
| Teste do túnel | Botão **Testar túnel**: consulta DNS pelo túnel e mostra o IP de saída visto de fora |
| Chave protegida | A chave privada do túnel fica cifrada (AES-256-GCM) no Keystore do Android |
| Update | **Ajustes > Update**: consulta as Releases do GitHub, mostra as novidades e atualiza o app por cima, com download dentro do app. Selo verde pulsante quando há versão nova |
| Privacidade | A internet só é usada para o túnel (servidor que você configurou) e para consultar/baixar versões nas Releases do GitHub. Nenhum dado seu é enviado |

## Como funciona (bloqueio)

O Android permite criar uma VPN local. O NetBloq cria uma, mas só roteia para ela os apps bloqueados
(`addAllowedApplication`). Todo pacote que esses apps tentam enviar chega à interface virtual e é descartado.
Os demais apps nem passam pela VPN, então não sofrem nenhum efeito. As rotas cobrem IPv4 e IPv6 para não
deixar brecha.

## Como funciona (túnel)

O NetBloq lê os pacotes da interface virtual. Para cada um ele descobre qual app o gerou
(`getConnectionOwnerUid`): se o app está bloqueado, o pacote é descartado; senão, é cifrado e enviado ao servidor
WireGuard por UDP. As respostas voltam, são decifradas e entregues ao app. O handshake (Noise IKpsk2), a troca de
chaves a cada 2 minutos, o keepalive e a janela anti-repetição seguem a especificação do WireGuard.
Os algoritmos vêm do BouncyCastle; o app só monta o protocolo. Para conseguir um servidor, veja
[`SERVIDOR-WIREGUARD.md`](SERVIDOR-WIREGUARD.md).

## Como gerar o APK (só pelo site do GitHub)

1. Crie um repositório novo no GitHub (por exemplo `netbloq`).
2. Envie **todo o conteúdo desta pasta** para a branch `main` (botão *Add file > Upload files*).
3. Confirme que o arquivo do workflow ficou exatamente em: **`.github/workflows/build-apk.yml`**.
   Se o upload ignorar a pasta oculta `.github`, use *Add file > Create new file* e digite esse caminho
   completo no nome do arquivo; depois cole o conteúdo do `build-apk.yml`.
4. Abra a aba **Actions**. O fluxo **Gerar APK** roda sozinho a cada envio (também dá para rodar manualmente).
5. Quando ficar verde, o APK `NetBloqPro.apk` aparece em **Releases** (coluna da direita da página do repositório) e também como artefato **NetBloq-apk** na execução.
6. Instale no celular (permita instalar de fontes desconhecidas).

Se o Actions ficar vermelho, copie as linhas que começam com `e: ` ou `What went wrong:` e envie para correção.

> O arquivo `app/netbloq.jks` é a chave de assinatura fixa. Mantenha-o no repositório: é ele que permite
> instalar versões novas por cima da anterior, sem desinstalar.

## Atualização pelo próprio app (Update)

- **O repositório precisa ser público**: o app lê `https://api.github.com/repos/willianwrr1-oss/bloqueio-internet/releases/latest` sem login.
- Cada execução do Actions publica uma Release com a tag `v<versão>-<versionCode>` (ex.: `v1.2.0-29512345`) e o APK de nome fixo `NetBloqPro.apk`.
- **Versão:** vem de uma única fonte, o primeiro `## x.y.z` de `app/src/main/assets/historico.txt`. Para lançar uma versão nova,
  escreva um bloco novo no topo desse arquivo (`## 1.3.0` e os itens com `- `); o texto vira as novidades da Release.
- **versionCode:** minutos desde 1970, calculado no workflow. Sempre cresce; nunca volte a usar o número da execução.
- **Assinatura:** o resumo de cada execução mostra o SHA-256 da assinatura. Ele tem de ser igual em todos os builds.
- A **primeira instalação com a função Update precisa ser manual** (APK baixado pelo navegador). Dali em diante, *Ajustes > Update > Atualizar agora*.
- O APK baixado fica em `cache/update/` e é apagado toda vez que o app abre (o Android não deixa apagar durante a instalação).
- Na Pasta Segura o NetBloq é uma cópia separada: atualize lá também.
- Se aparecer "app não instalado": assinatura diferente da instalada ou `versionCode` menor ou igual.

## Primeiro uso

1. Abra o app e vá em **Aplicativos**. Marque os apps que devem ficar sem internet
   (toque na linha para marcar Wi-Fi e dados juntos, ou nos ícones para escolher a rede).
2. Volte em **Início** e toque no botão grande. Na primeira vez o Android pede permissão de VPN.
3. Opcional: adicione o atalho **Bloqueio de rede** nas configurações rápidas.

## Proteção extra recomendada

Em *Ajustes > Ajustes de VPN* (ou nas configurações de VPN do Android), abra o NetBloq e ative
**VPN sempre ativa** e **Bloquear conexões sem VPN**. Assim, se o serviço for encerrado pelo sistema,
os apps marcados continuam sem internet.

## Limitações

- **O túnel foi escrito sem teste contra um servidor real.** A lógica do handshake foi conferida contra um servidor
  de referência escrito em Python direto da especificação, mas a primeira conexão de verdade é o teste. Se não
  conectar, a aba Túnel mostra o motivo; me envie a mensagem.
- Não há papel de respondedor (o app sempre inicia), nem cookie reply (servidor sob ataque), nem vários peers.
- A criptografia em Kotlin puro serve para streaming e navegação; não espere a velocidade do cliente oficial.
- A permissão de internet do app serve para o túnel e para a função Update. O próprio NetBloq nunca é bloqueado pela lista, mas, com o bloqueio ligado, sem túnel e sem nenhum app marcado, o Android manda o tráfego dele para a VPN e ele fica sem internet: desligue o bloqueio para atualizar.
- O Android só admite **uma VPN ativa por vez**; por isso o bloqueio e o túnel moram no mesmo serviço. Com outra VPN ligada, o NetBloq é desligado (e o inverso).
- O bloqueio vale para toda a rede do app, inclusive a rede local (impressora, Chromecast).
- Um app bloqueado vai tentar de novo várias vezes; isso aparece como "tentativas barradas" e não gasta dados.
- Fabricantes com economia de bateria agressiva podem encerrar o serviço; libere o app em *Ajustes > Bateria*.

## Estrutura

```
.github/workflows/build-apk.yml      fluxo que gera o APK
app/src/main/java/com/willian/netbloq/
  App.kt, MainActivity.kt
  update/ Updater (GitHub Releases, download, instalação), UpdateFileProvider
  data/   Models, Prefs (configurações), AppRepository (lista de apps e ícones)
  vpn/    FirewallService (VPN), NetTracker (Wi-Fi/dados), BootReceiver, FirewallTile, Firewall
  wg/     WgConfig (.conf), WgCrypto (primitivas), WgTunnel (protocolo WireGuard)
  ui/     Theme, Common, HomeScreen, AppsScreen, TunnelScreen, SettingsScreen, UpdateScreen
app/src/main/assets/historico.txt    histórico de versões (fonte única da versão e das novidades)
```
