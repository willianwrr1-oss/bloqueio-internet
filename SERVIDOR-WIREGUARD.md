# Como conseguir um servidor WireGuard

O túnel do NetBloq precisa de um servidor WireGuard do outro lado. Ele recebe o tráfego cifrado e o entrega à internet.
Tudo o que sai do celular passa por esse servidor, então quem o controla pode ver o seu tráfego (o que está dentro de HTTPS continua protegido).

O app só precisa de **um arquivo `.conf`** (ou o texto dele). Em *Túnel > Importar arquivo .conf* ou *Colar texto*.

## Caminho 1: provedor de VPN com arquivo WireGuard (sem terminal)

Provedores que deixam baixar um `.conf` para usar em apps de terceiros: Mullvad, IVPN, Proton VPN (nos planos pagos) e outros.
Confira no site do provedor se o seu plano libera a configuração manual do WireGuard, porque planos gratuitos costumam não liberar.

1. Entre na conta do provedor pelo navegador.
2. Procure a área de *WireGuard* / *Configuração manual* / *Downloads*.
3. Gere a configuração, escolha o país do servidor e baixe o `.conf`.
4. No NetBloq: aba **Túnel > Importar arquivo .conf**.

Vantagem: nada para administrar. Desvantagem: você confia no provedor.

## Caminho 2: servidor seu (VPS ou Raspberry Pi em casa)

Dá mais controle e custa pouco, mas tem um passo de terminal **no servidor** (não no celular).

1. Contrate um VPS simples com Ubuntu ou Debian (o menor plano serve) e abra o console web do provedor.
2. Rode o instalador do projeto open source `angristan/wireguard-install` (confira o comando atual na página dele no GitHub) e responda às perguntas. Porta UDP padrão: 51820.
3. No fim ele cria um cliente e gera um arquivo `.conf` e um QR code. Copie o texto do `.conf`.
4. No NetBloq: aba **Túnel > Colar texto**.

Libere a porta UDP escolhida no firewall do provedor do VPS.

## O que conferir no `.conf`

```
[Interface]
PrivateKey = ...
Address = 10.x.x.x/32
DNS = 10.x.x.x
[Peer]
PublicKey = ...
AllowedIPs = 0.0.0.0/0, ::/0
Endpoint = servidor:51820
PersistentKeepalive = 25
```

- `AllowedIPs = 0.0.0.0/0, ::/0` envia toda a internet pelo túnel.
- `PersistentKeepalive = 25` ajuda a manter a conexão viva atrás de operadora ou Wi-Fi com NAT.
- O app lê um único `[Peer]`.

## Se não conectar

- O relógio do celular precisa estar correto (o handshake leva a hora).
- Confira Endpoint, porta (UDP) e se o servidor está no ar.
- Veja a mensagem na aba **Túnel**. "Não foi possível encontrar o servidor" indica problema de nome/DNS ou sem rede.
- Um `.conf` com mais de um `[Peer]` usa só o primeiro.
