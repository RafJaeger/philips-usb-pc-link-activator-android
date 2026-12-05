# Philips USB PC Link Activator for Android

Android app that activates the **USB PC Link** of Philips micro systems (FWM, FWC and MCM) and turns the stereo into a speaker for your phone, TV box or smart TV, with the playing song on the stereo's display. It is the Android version of the [Windows app](https://github.com/RafJaeger/philips-usb-pc-link-activator-windows).

App para Android que ativa o **USB PC Link** dos micro systems Philips (FWM, FWC e MCM): o rádio vira caixa de som do celular, da TV box ou da smart TV, e mostra no visor a música que está tocando. É a versão Android do [app para Windows](https://github.com/RafJaeger/philips-usb-pc-link-activator-windows).

## Recursos

- **Ativação automática:** ao ligar o rádio na USB (cabo OTG no celular), o app abre, pede o acesso USB uma vez e ativa o PC Link sozinho. Funciona em segundo plano, com outros apps abertos.
- **Aparelhos:**
  - FWM / FWC `0471:0111` (controle na interface 3);
  - FW-C577 `0471:0110` (controle na interface 2, canal de respostas A4F2/B0A0);
  - MCM com a inicialização do Philips Sound Agent 2.
- **Visor do rádio:**
  - modos Música (título e artista), Relógio, Aparelho (memória/bateria), Internet, Texto livre e Auto;
  - efeitos Rolar, Quicar e Digitar;
  - avisos VOL, MUDO, PLAY e PAUSA, e notificações do Android (app e título; o texto da mensagem é opcional);
  - os dois botões de playlist do rádio trocam o modo.
- **Botões do rádio:** play, pausa, próxima, anterior e volume comandam qualquer player do Android.
- **Equalizador estilo Sound Agent:** 10 bandas (31 Hz a 16 kHz), predefinições e VBass.
- **Tela:**
  - visor de matriz de pontos espelhando o rádio;
  - funciona por toque e pelo **controle remoto** (TV box e smart TV);
  - cor do visor e tema (claro/escuro) personalizáveis.

## Instalação

1. Baixe o APK e abra no aparelho (Android 5.0 ou mais novo).
2. **Play Protect:** ele pode bloquear a instalação porque o app pede acesso às notificações (usado para ler a música). Toque em *Mais detalhes → Instalar assim mesmo* ou, se não aparecer, desative a verificação do Play Protect só para instalar.
3. Ligue o rádio na USB, em **PC LINK**, e aceite o acesso USB (pode marcar "usar sempre").
4. No app, toque em **Permitir mostrar a música** e ative o **Philips PC Link**. No Android 13 ou mais novo, se a chave estiver bloqueada ("configuração restrita"): *Configurações → Aplicativos → Philips PC Link → ⋮ → Permitir configurações restritas*.

## Compilar

Não usa Gradle nem Android Studio, só as ferramentas do Android SDK:

- JDK 17 ou mais novo;
- Android SDK com `platforms;android-35` e `build-tools;36.0.0`.

```powershell
powershell -ExecutionPolicy Bypass -File .\build_apk.ps1
```

O script compila o Java, gera o `classes.dex`, empacota, alinha e assina o `PhilipsPcLink.apk`. Se não houver `debug.keystore`, ele cria uma chave nova. A chave nunca vai para o git.

## Estrutura

| Arquivo | Função |
| --- | --- |
| `UsbLink.java` | Transferências USB com o chip UAC3553B: memória, canal de respostas (A544 ou A4F2/B0A0), ativação FWM e MCM, relatórios HID |
| `PcLinkSession.java` | Protocolo PhilipsRemote (MusicMatch): respostas aos pedidos `80 xx` e avisos `02 A1/A2` |
| `SoundAgent.java` | Pedidos `80 60` a `80 6F` dos MCM (Sound Agent 2) |
| `DisplayComposer.java` | Modos, efeitos, avisos e notificações do visor |
| `PcLinkService.java` | Serviço em segundo plano: ativa, responde, atualiza o visor e repassa os botões |
| `AndroidHost.java` | Player em reprodução, teclas de mídia, volume, memória, bateria e rede |
| `Equalizer10.java` | Equalizador de 10 bandas (DynamicsProcessing / Equalizer do Android) |
| `MainActivity.java`, `Ui.java`, `LcdView.java` | Interface (toque e controle remoto) |

## Créditos

- **Rafael Jaeger (RafJaeger):** ideia, testes no FW-M589/FWM589 e o app para Windows.
- **[geracerejo](https://github.com/geracerejo):** suporte ao FW-C577 `0471:0110` (interface de controle MI_02 e o canal de respostas A4F2/B0A0).
- Comunidade Linux do USB PC Link: informações públicas sobre a ativação do `0471:0111`.

## Licença

MIT. Veja [LICENSE](LICENSE).
