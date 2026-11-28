# NetBloq Pro

Aplicativo Android que corta o acesso à internet de apps específicos, sem root.

- **Pacote:** `com.willian.netbloq`
- **Compatibilidade:** Android 10 ou superior (minSdk 29, targetSdk 34)
- **Linguagem:** Kotlin + Jetpack Compose (Material 3), tema claro e noturno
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
| Privacidade | O app **não tem permissão de internet**. Tudo acontece dentro do aparelho |

## Como funciona

O Android permite criar uma VPN local. O NetBloq cria uma, mas só roteia para ela os apps bloqueados
(`addAllowedApplication`). Todo pacote que esses apps tentam enviar chega à interface virtual e é descartado.
Os demais apps nem passam pela VPN, então não sofrem nenhum efeito. As rotas cobrem IPv4 e IPv6 para não
deixar brecha.

## Como gerar o APK (só pelo site do GitHub)

1. Crie um repositório novo no GitHub (por exemplo `netbloq`).
2. Envie **todo o conteúdo desta pasta** para a branch `main` (botão *Add file > Upload files*).
3. Confirme que o arquivo do workflow ficou exatamente em: **`.github/workflows/build-apk.yml`**.
   Se o upload ignorar a pasta oculta `.github`, use *Add file > Create new file* e digite esse caminho
   completo no nome do arquivo; depois cole o conteúdo do `build-apk.yml`.
4. Abra a aba **Actions**. O fluxo **Gerar APK** roda sozinho a cada envio (também dá para rodar manualmente).
5. Quando ficar verde, abra a execução e baixe o artefato **NetBloq-apk**. Dentro está o `.apk`.
6. Instale no celular (permita instalar de fontes desconhecidas).

Se o Actions ficar vermelho, copie as linhas que começam com `e: ` ou `What went wrong:` e envie para correção.

> O arquivo `app/netbloq.jks` é a chave de assinatura fixa. Mantenha-o no repositório: é ele que permite
> instalar versões novas por cima da anterior, sem desinstalar.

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

- O Android só admite **uma VPN ativa por vez**. Com outra VPN ligada, o NetBloq é desligado (e o inverso).
- O bloqueio vale para toda a rede do app, inclusive a rede local (impressora, Chromecast).
- Um app bloqueado vai tentar de novo várias vezes; isso aparece como "tentativas barradas" e não gasta dados.
- Fabricantes com economia de bateria agressiva podem encerrar o serviço; libere o app em *Ajustes > Bateria*.

## Estrutura

```
.github/workflows/build-apk.yml      fluxo que gera o APK
app/src/main/java/com/willian/netbloq/
  App.kt, MainActivity.kt
  data/   Models, Prefs (configurações), AppRepository (lista de apps e ícones)
  vpn/    FirewallService (VPN), NetTracker (Wi-Fi/dados), BootReceiver, FirewallTile, Firewall
  ui/     Theme, Common, HomeScreen, AppsScreen, SettingsScreen
```
