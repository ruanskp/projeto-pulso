# Projeto Pulso

Aplicativo Android de monitoramento de hardware e diagnóstico local, desenvolvido em Kotlin e Jetpack Compose. A interface em português atualiza os indicadores a cada dois segundos enquanto a tela está ativa. O relatório JSON registra os dados disponíveis e o resultado das verificações no momento da exportação.

| Indicador | Fonte no Android |
| --- | --- |
| Memória RAM | `ActivityManager.MemoryInfo` |
| Armazenamento interno | `StatFs` no volume de dados do app |
| Nível, temperatura e estado da bateria | `ACTION_BATTERY_CHANGED` |
| Chip, arquiteturas e processadores lógicos disponíveis | `Build` e `Runtime.availableProcessors()` |
| Catálogo e eventos ao vivo do sensor selecionado | `SensorManager` |

Leituras indisponíveis aparecem como tal na tela e como `null` nos campos correspondentes do relatório. O modelo do chip depende do Android 12 ou superior e da informação publicada pelo fabricante. Os valores ao vivo do sensor seguem a ordem e as unidades definidas pelo Android para o tipo exibido. No emulador os valores de bateria e sensores podem vir dos controles do dispositivo virtual. O app funciona offline e grava o relatório no destino escolhido pelo usuário.

## Compilar no Windows

Use JDK 17, Android SDK Platform 36, Build Tools 35.0.0 e Platform Tools. O Gradle Wrapper baixa a versão 8.13 e verifica seu SHA-256. O APK suporta Android 8.0 (API 26) ou superior.

```powershell
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

APK de debug em `app/build/outputs/apk/debug/app-debug.apk`. O VS Code pode abrir a pasta do projeto. O Android Studio fornece o SDK Manager e o Device Manager.

## Executar pelo ADB

No celular, ative a depuração USB, conecte por um cabo de dados e aceite a chave RSA que aparece no aparelho. No emulador, crie e inicie um dispositivo virtual no Device Manager do Android Studio. Com o destino desbloqueado, execute:

```powershell
$adb = "$env:ANDROID_HOME\platform-tools\adb.exe"
& $adb devices -l
python scripts/android_smoke.py app/build/outputs/apk/debug/app-debug.apk --adb $adb
```

Com vários destinos conectados, acrescente `--serial SERIAL` ao comando Python. O teste instala o APK, abre a atividade e verifica se o painel de hardware aparece.

## Exportar e analisar um relatório

No app, abra **Diagnóstico automático**, toque em **Exportar relatório JSON** e escolha o destino. No relatório da versão 1, `captured_at` usa UTC, os tamanhos usam bytes, a temperatura usa graus Celsius e a bateria usa uma escala de 0 a 100. O relatório inclui o inventário de sensores. A tela mostra os eventos do sensor selecionado enquanto a leitura estiver ativa.

O diagnóstico usa o sinal de pouca memória do Android, alerta com menos de 10% de espaço livre, com carga em 15% ou abaixo e com temperatura da bateria a partir de 45 °C. São critérios de triagem para o estado observado no momento da coleta.

```powershell
python -m unittest discover -s tests -v
python -m diagnostics .\reports\pulso.json

docker build --target test -t pulso-test .
docker build -t pulso-diagnostics .
docker run --rm --mount "type=bind,source=$(Resolve-Path .\reports),target=/reports,readonly" pulso-diagnostics /reports/pulso.json
```

Os testes Python usam apenas a biblioteca padrão. No Windows, o Docker Desktop com WSL 2 é usado para a etapa em contêiner. [Instalação do Docker Desktop no Windows](https://docs.docker.com/desktop/setup/install/windows-install/).

## GitHub Actions

O workflow valida o Gradle Wrapper, roda testes unitários e lint do Android, gera o APK de debug e disponibiliza o arquivo como artefato. Em paralelo, o Docker executa os testes Python e monta a imagem de análise. A rotina roda em pushes, pull requests e sob demanda.
