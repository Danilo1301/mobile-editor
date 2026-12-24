# Mobile 3D Editor

Editor de modelos do GTA San Andreas (DFF + TXD, versão de PC) para Android.
É um projeto novo, inspirado nas funções do ZModeler for Android 2.5 beta (ver `docs/ANALISE_ZMODELER.md`),
sem código nem imagens dele.

**Estado: versão 0.1.** A leitura, edição e gravação foram testadas com os modelos de `models/`.
A interface Android passou só por checagem de tipos: **nunca foi compilada como APK nem executada em aparelho.**

## Abrir e compilar

1. Instale o Android Studio e abra esta pasta (`File > Open`).
2. A primeira sincronização baixa o Gradle 8.13, o plugin do Android 8.13 e o SDK 36.
   São centenas de MB ou mais: **faça no Wi-Fi.** O projeto não usa nenhuma outra biblioteca.
3. Ligue o celular com depuração USB e clique em Run. Precisa de Android 7.0 ou mais novo.

Testes do núcleo (depois da primeira sincronização): `gradlew.bat :core:selfTest`

## O que já faz

- Abre DFF e TXD pelo seletor de arquivos; TXDs extras (ex.: `vehicle.txd`) só para visualização.
- Visualização 3D: textura, cor de material, transparência, aramado, vistas prontas.
- Hierarquia de peças e dummies: selecionar, ocultar, renomear, duplicar, apagar, trocar o pai,
  criar dummy, importar peça de outro DFF.
- Mover, girar e escalar por toque ou digitando o valor (malha ou pivô).
- Faces: selecionar por toque, caixa, ligadas ou material; destacar em nova peça; apagar.
- Unir peças.
- Materiais: cor, opacidade, textura, ambiente/especular/difusa.
- UV: espelhar, girar, mover, escalar.
- TXD: ver, exportar PNG, substituir, adicionar e remover (grava DXT1/DXT5 com mipmaps).
- OBJ: exportar modelo ou peça; substituir a malha de uma peça.
- Reparar nomes repetidos ou vazios.
- Desfazer e refazer.

## Controles

| Gesto | Ação |
|---|---|
| Arrastar com 1 dedo | Girar a câmera (ou aplicar Mover/Girar/Escalar/Caixa) |
| 2 dedos | Deslocar e zoom |
| Toque | Selecionar peça, dummy ou face |
| Segurar item na lista | Menu da peça |

## Como se usa

1. `Arquivo > Abrir DFF`, depois `Arquivo > Abrir TXD do modelo`.
2. Edite.
3. `Arquivo > Salvar DFF como…` e, se mexeu em texturas, `Salvar TXD como…`.

Guarde sempre uma cópia do original.

## Limites conhecidos

- Só DFF/TXD de PC. Formatos nativos de celular e console não são editáveis.
- Personagens (com esqueleto): só materiais, UV e texturas. A geometria e os ossos ficam travados.
- A colisão embutida é preservada, mas **não acompanha** peças movidas ou editadas.
- Depois de unir, o nó da peça de origem continua como dummy (o jogo procura nomes específicos).
- O arquivo de carro traz uma roda só; o jogo a repete nas outras posições.
- DFF travado pelo autor (marca `0xF21E`) não é aberto. É proposital.
- Se o Android encerrar o app em segundo plano, o que não foi salvo se perde.

## Falta fazer (existe no ZModeler)

- Animações IFP (carregar, tocar, salvar) e modo pose / pintura de pesos.
- Editor de UV visual (arrastar ilhas).
- Primitivas (cubo, esfera, cilindro) e importação 3DS.
- Opção de compatibilidade Android da ferramenta de reparo.
- Vários modelos abertos em abas.
- Ray tracing.
- Outros idiomas (hoje só português).

## Estrutura

```
core/   Java puro: DFF, TXD, DXT, OBJ, malha, desfazer, câmera e seleção (+ testes)
app/    Android: tela, gestos, OpenGL ES 2.0
docs/   Análise do ZModeler
```

Para acrescentar uma função: a operação entra em `core` (normalmente `DffModel` ou `Geometry`),
ganha um caso em `SelfTest`, e o botão entra em `MainActivity` chamando `edit(() -> ...)`,
que já cuida do desfazer.

## Licença

GPL-3.0-or-later (`LICENSE`). O formato foi estudado e conferido com o
[DragonFF](https://github.com/Parik27/DragonFF), que é GPL-3.0; se publicar o app, publique também a source.

Não publique a pasta `models/` (arquivos do jogo) nem o APK analisado; o `.gitignore` já os ignora.
