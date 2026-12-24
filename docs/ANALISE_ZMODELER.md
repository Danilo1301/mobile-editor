# Análise do ZModeler for Android 2.5 beta

Arquivo analisado: `ZModeler for Android_2.5 beta.apk` (3,0 MB)
SHA-256: `45c16c1acc302da97f13ab8ae1ecf4b8512f592478fce9790713282ee08826c6`

Método: descompactação do APK, leitura do manifesto, dos arquivos de idioma e shaders,
e descompilação do `classes.dex` com jadx para entender o comportamento. O código descompilado
pertence ao autor original e **não faz parte deste projeto**.

## Visão geral

| Item | Valor |
|---|---|
| Pacote | `com.fastsmartsystem.saf` |
| Versão | 2.5 beta (versionCode 12) |
| Android | minSdk 18, targetSdk 29 |
| Linguagem | Java |
| Motor | próprio ("ForceX", `com.forcex`): interface, 3D e arquivos, tudo em OpenGL ES |
| Nativo | `libfxcore.so` (aparenta ser a ponte de gráficos/áudio) e `libfxaudio.so` |
| Tela | paisagem |

## Arquivos que ele manipula

- **DFF** (PC, GTA SA): abre e grava. Recusa DFF da versão Android do jogo.
- **OBJ**: importa e exporta. **3DS**: só importa.
- **Texturas**: PNG soltos. Não há suporte a TXD (o editor novo adiciona).
- **IFP**: animações (carregar, tocar, salvar).
- **COL**: extrai a colisão embutida no DFF.

## Funções

| Área | ZModeler | Editor novo 0.1 |
|---|---|---|
| Árvore de peças (mostrar, renomear, copiar, mover, apagar) | sim | sim |
| Adicionar nó / importar peça de outro DFF | sim | sim |
| Transformar (mover, girar, escalar) | sim | sim |
| Attach (unir) | sim | sim |
| Detach (normal, caixa, esfera) | sim | toque, caixa, ligadas, material |
| Editor de materiais | sim | sim |
| Ferramentas UV (espelhar) | sim | sim |
| Editor UV visual | sim | não |
| Gerenciador de texturas | PNG | TXD |
| Reparar DFF (nomes) | sim | sim |
| Reparar DFF (compatibilidade Android) | sim | não |
| Desfazer | sim | desfazer e refazer |
| Part player (ver partes uma a uma) | sim | não (há ocultar) |
| Modo pose / pesos de osso | sim | não |
| Animações IFP | sim | não |
| Primitivas (cubo, esfera, cilindro) | sim | não |
| Ray tracing | sim | não |
| Abas com vários arquivos | sim | não |
| Vistas, aramado, caixa envolvente | sim | vistas e aramado |
| Loja on-line (ZMStore) e envio de erros | sim | não se aplica |
| Idiomas | inglês, espanhol | português |

## Observações

- **Trava de autor:** se um Atomic tem o plugin `0xF21E`, o ZModeler se recusa a abrir o arquivo.
  O editor novo mantém o mesmo respeito à vontade de quem fez o modelo.
- `assets/gtacache/` traz texturas genéricas de veículos do jogo. Não foram copiadas;
  carregue o `vehicle.txd` do seu jogo como TXD extra.
- O ZModeler reconstrói o DFF a partir do que ele entende. O editor novo guarda a árvore
  original e reescreve só o que mudou: abrir e salvar sem editar gera um arquivo idêntico.
