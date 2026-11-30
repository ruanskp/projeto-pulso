# Pulso

[![Pulso CI](https://github.com/ruanskp/projeto-pulso/actions/workflows/ci.yml/badge.svg)](https://github.com/ruanskp/projeto-pulso/actions/workflows/ci.yml)

**Aplicativo Android de monitoramento e diagnóstico para entender o que está acontecendo com o celular.** O Pulso reúne leituras de hardware, investiga sinais de lentidão e ajuda a liberar espaço encontrando fotos idênticas.

Feito por **Ruan Dev** como projeto de estágio. A interface é em português e as análises rodam no próprio aparelho.

<img src="docs/painel.png" alt="Painel do Pulso no emulador Android, com indicadores de RAM, armazenamento e gráfico de uso de memória" width="320">

## O que dá para demonstrar

| Recurso | O que o Pulso mostra |
| --- | --- |
| **Painel de hardware** | RAM, armazenamento interno, carga e temperatura da bateria, dados do processador e sensores. O painel coleta novas leituras a cada dois segundos enquanto a tela está ativa. |
| **Investigação de lentidão** | Coleta 15 leituras em cerca de 30 segundos, indica possíveis fatores e compara o resultado com o teste anterior. |
| **Taxa de rede** | Velocidades de recebimento e envio e a participação de cada uma no tráfego recente. Com o **Acesso ao uso** liberado, a investigação lista os três apps com maior consumo registrado nas últimas 24 horas. |
| **Temperatura** | Gráfico da temperatura da bateria, pico recente e orientação quando a leitura chega a 45 °C. |
| **Sensores** | Sensores disponíveis, explicações em português e leitura ao vivo do sensor selecionado. |
| **Fotos duplicadas** | Compara o conteúdo das imagens da pasta escolhida. Mostra o espaço recuperável e permite excluir cópias em lote após confirmação. |
| **Relatório JSON** | Exporta uma captura do hardware, o inventário dos sensores e o resultado do diagnóstico automático para análise com Python ou Docker. |

Para uma demonstração curta, abra **Investigar lentidão**, rode o teste e mostre a conclusão. Depois, copie uma foto com outro nome, selecione a pasta em **Fotos duplicadas** e mostre como o app reconhece as duas pelo conteúdo.

## Como funciona

- **Tela e coleta.** Kotlin e Jetpack Compose. As fontes incluem `ActivityManager`, `StatFs`, `BatteryManager`, `SensorManager` e `TrafficStats`.
- **Diagnóstico.** Os critérios de triagem são o sinal de pouca memória do Android, menos de 10% de espaço livre, carga de até 15% e temperatura de bateria a partir de 45 °C. A investigação de lentidão observa memória, espaço e temperatura.
- **Rede.** O gráfico usa a diferença dos contadores totais de tráfego entre amostras. O ranking é uma consulta separada ao histórico do Android. A porcentagem expressa a participação no tráfego medido.
- **Fotos.** O seletor de pastas do Android delimita o acesso do app. O Pulso calcula o SHA-256 dos arquivos em blocos, agrupa imagens idênticas e revalida as cópias antes de excluir. A busca examina os arquivos diretamente na pasta escolhida.
- **Exportação.** O relatório de versão 1 usa UTC para a data, bytes para tamanhos e °C para temperatura. Leituras indisponíveis são representadas por `null`.

| Onde olhar | Responsabilidade |
| --- | --- |
| [MainActivity.kt](app/src/main/java/br/dev/pulso/MainActivity.kt) e [DashboardVisuals.kt](app/src/main/java/br/dev/pulso/DashboardVisuals.kt) | Interface, cartões, gráficos e fluxo de exportação |
| [Hardware.kt](app/src/main/java/br/dev/pulso/Hardware.kt) e [Diagnosis.kt](app/src/main/java/br/dev/pulso/Diagnosis.kt) | Coleta de hardware, formato do relatório e regras de diagnóstico |
| [SlownessPanel.kt](app/src/main/java/br/dev/pulso/SlownessPanel.kt) e [ActivityMonitor.kt](app/src/main/java/br/dev/pulso/ActivityMonitor.kt) | Investigação de lentidão, rede e temperatura |
| [DuplicatePhotos.kt](app/src/main/java/br/dev/pulso/DuplicatePhotos.kt) | Busca, revisão e limpeza de fotos idênticas |
| [diagnostics](diagnostics/) e [Dockerfile](Dockerfile) | Analisador de relatórios e ambiente em contêiner |

## Compilar e abrir o app

Requisitos do projeto: **JDK 17**, **Android SDK Platform 36**, **Build Tools 35.0.0** e **Platform Tools**. O APK é compatível com **Android 8.0 (API 26)** ou superior. No Windows, na raiz do repositório:

```powershell
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

O APK de debug fica em `app/build/outputs/apk/debug/app-debug.apk`. Você pode copiar o arquivo para o celular e abrir pelo gerenciador de arquivos, ou instalar e verificar a abertura do painel via ADB:

```powershell
$adb = "$env:ANDROID_HOME\platform-tools\adb.exe"
& $adb devices -l
python scripts/android_smoke.py app/build/outputs/apk/debug/app-debug.apk --adb $adb
```

Com vários aparelhos ou emuladores conectados, acrescente `--serial SERIAL`. Para um celular via USB, ative a depuração USB e aceite a autorização no aparelho.

## Analisar um relatório

No app, abra **Diagnóstico automático → Exportar relatório JSON**. Copie o arquivo para a pasta `reports` na raiz do projeto com o nome `pulso.json`.

```powershell
python -m unittest discover -s tests -v
python -m diagnostics .\reports\pulso.json

docker build --target test -t pulso-test .
docker build -t pulso-diagnostics .
docker run --rm --mount "type=bind,source=$(Resolve-Path .\reports),target=/reports,readonly" pulso-diagnostics /reports/pulso.json
```

O analisador usa a biblioteca padrão do Python. O contêiner lê o JSON, imprime os resultados no terminal e encerra.

## Validação

O [workflow de CI](.github/workflows/ci.yml) compila o APK de debug, executa testes unitários e lint do Android e publica o APK como artefato da execução. Uma etapa separada executa os testes do analisador e monta a imagem Docker.

Os fluxos principais foram validados em emulador Android API 36. O teste incluiu eventos simulados de sensores, duas investigações de lentidão, cancelamento e confirmação da limpeza, e análise no Docker de um JSON exportado pelo app. Sensores físicos, acesso à galeria e histórico de rede variam conforme o aparelho e as permissões.
