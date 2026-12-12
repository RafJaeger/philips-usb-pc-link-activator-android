# Philips USB PC Link Activator for Android

**[English](#english) · [Português](#portugues)**

Android version of the [Windows app](https://github.com/RafJaeger/philips-usb-pc-link-activator-windows). The app is in English, Portuguese and Spanish: it follows the device language, and you can also choose it in *Settings*.

<a id="english"></a>
## English

Activates the **USB PC Link** of Philips micro systems (FWM, FWC and MCM). The stereo becomes the speaker of your phone, TV box or smart TV and shows the playing song on its display.

### Features

- **Automatic activation:** plug the stereo in by USB (OTG cable on a phone) and the app opens, asks for USB access once and switches PC Link on. It keeps working in the background while other apps are open.
- **Stereos:**
  - FWM / FWC `0471:0111` (control on interface 3);
  - FW-C577 `0471:0110` (control on interface 2, A4F2/B0A0 reply channel);
  - MCM, with the Philips Sound Agent 2 start-up.
- **Stereo display:**
  - modes Music (title and artist), Clock, Device (memory/battery), Internet, Free text and Auto;
  - Scroll, Bounce and Type effects;
  - VOL, MUTE, PLAY and PAUSE notices, and Android notifications (app and title; the message text is optional);
  - the stereo's two playlist buttons change the mode.
- **Stereo buttons:** play, pause, next, previous and volume control any Android player.
- **Sound Agent style equalizer:** 10 bands (31 Hz to 16 kHz), presets and VBass.
- **Screen:**
  - dot-matrix display mirroring the stereo;
  - works by touch and with a **TV remote** (TV boxes and smart TVs);
  - display colour and theme (light/dark) can be changed;
  - English, Portuguese and Spanish.

### Installing

1. Download the APK and open it on the device (Android 5.0 or newer).
2. **Play Protect** may block the installation because the app asks for notification access (used to read the song). Press *More details → Install anyway* or, if that is not offered, turn off Play Protect scanning only while installing.
3. Plug the stereo in by USB, select **PC LINK** on it and accept the USB access (you can tick "always").
4. In the app, press **Allow showing the song** and enable **Philips PC Link**. On Android 13 or newer, if the switch is blocked ("restricted setting"): *Settings → Apps → Philips PC Link → ⋮ → Allow restricted settings*.

Tips:
- **TV boxes:** many have one **OTG port** that does not work as a host. If the stereo is not found, try another USB port.
- **No notification access screen** (some TV boxes): from a computer on the same network, run `adb shell cmd notification allow_listener com.rafjaeger.philipspclink/com.rafjaeger.philipspclink.MediaListener`. Everything else works without it.

### Building

No Gradle or Android Studio, only the Android SDK tools:

- JDK 17 or newer;
- Android SDK with `platforms;android-35` and `build-tools;36.0.0`.

```powershell
powershell -ExecutionPolicy Bypass -File .\build_apk.ps1
```

The script compiles the Java code, builds `classes.dex`, then packages, aligns and signs `PhilipsPcLink.apk`. If there is no `debug.keystore`, it creates a new key. Keys are never committed.

<a id="portugues"></a>
## Português

Ativa o **USB PC Link** dos micro systems Philips (FWM, FWC e MCM): o rádio vira caixa de som do celular, da TV box ou da smart TV, e mostra no visor a música que está tocando.

### Recursos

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
  - cor do visor e tema (claro/escuro) personalizáveis;
  - português, inglês e espanhol.

### Instalação

1. Baixe o APK e abra no aparelho (Android 5.0 ou mais novo).
2. **Play Protect:** ele pode bloquear a instalação porque o app pede acesso às notificações (usado para ler a música). Toque em *Mais detalhes → Instalar assim mesmo* ou, se não aparecer, desative a verificação do Play Protect só para instalar.
3. Ligue o rádio na USB, em **PC LINK**, e aceite o acesso USB (pode marcar "usar sempre").
4. No app, toque em **Permitir mostrar a música** e ative o **Philips PC Link**. No Android 13 ou mais novo, se a chave estiver bloqueada ("configuração restrita"): *Configurações → Aplicativos → Philips PC Link → ⋮ → Permitir configurações restritas*.

Dicas:
- **TV box:** muitas têm uma **porta OTG** que não funciona como "computador". Se o rádio não for encontrado, troque de porta USB.
- **Sem a tela de acesso às notificações** (algumas TV box): de um computador na mesma rede, rode `adb shell cmd notification allow_listener com.rafjaeger.philipspclink/com.rafjaeger.philipspclink.MediaListener`. O resto funciona sem isso.

### Compilar

Não usa Gradle nem Android Studio, só as ferramentas do Android SDK:

- JDK 17 ou mais novo;
- Android SDK com `platforms;android-35` e `build-tools;36.0.0`.

```powershell
powershell -ExecutionPolicy Bypass -File .\build_apk.ps1
```

O script compila o Java, gera o `classes.dex`, empacota, alinha e assina o `PhilipsPcLink.apk`. Se não houver `debug.keystore`, ele cria uma chave nova. Chaves nunca vão para o git.

## Source layout / Estrutura

| File | Role |
| --- | --- |
| `UsbLink.java` | USB transfers with the UAC3553B chip: memory, reply channel (A544 or A4F2/B0A0), FWM and MCM activation, HID reports |
| `PcLinkSession.java` | PhilipsRemote (MusicMatch) protocol: replies to `80 xx` requests and `02 A1/A2` notices |
| `SoundAgent.java` | MCM requests `80 60` to `80 6F` (Sound Agent 2) |
| `DisplayComposer.java` | Display modes, effects, notices and notifications |
| `PcLinkService.java` | Background service: activates, answers, updates the display and forwards the buttons |
| `AndroidHost.java` | Playing media, media keys, volume, memory, battery and network |
| `Equalizer10.java` | 10-band equalizer (Android DynamicsProcessing / Equalizer) |
| `L.java`, `Es.java` | Language (English / Portuguese / Spanish) |
| `MainActivity.java`, `Ui.java`, `LcdView.java` | User interface (touch and TV remote) |

## Credits / Créditos

- **Rafael Jaeger (RafJaeger):** idea, testing on the FW-M589/FWM589 and the Windows app.
- **[geracerejo](https://github.com/geracerejo):** FW-C577 `0471:0110` support (MI_02 control interface and A4F2/B0A0 reply channel).
- USB PC Link Linux community: public information about the `0471:0111` activation.

## License / Licença

Uso gratuito, proibido vender. Non-commercial: free to use and modify, selling is not allowed. See [LICENSE](LICENSE).
