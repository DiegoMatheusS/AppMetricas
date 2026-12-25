# Modelos de IA

## magic_touch.tflite

- **O que faz:** a partir de um ponto na imagem, separa o objeto que está nele.
- **Origem:** MediaPipe Interactive Segmenter (MagicTouch), Google. Baixado sem alterações de
  https://storage.googleapis.com/mediapipe-models/interactive_segmenter/magic_touch/float32/1/magic_touch.tflite
- **SHA-256:** e24338a717c1b7ad8d159666677ef400babb7f33b8ad60c4d96db4ecf694cd25
- **Licença:** Apache License 2.0 ([texto](LICENSE-Apache-2.0.txt)), segundo o cartão do modelo:
  https://storage.googleapis.com/mediapipe-assets/Model%20Card%20MagicTouch.pdf
- **Entrada:** 512 × 512 × 4 (vermelho, verde, azul e o ponto tocado, de 0 a 1). **Saída:** 512 × 512, de 0 a 1.

## straight_lines.tflite

- **O que faz:** acha as linhas retas de uma imagem, como as arestas de uma caixa e os rejuntes de um piso.
- **Origem:** M-LSD-tiny 512 (NAVER Corp.), arquivo `tflite_models/M-LSD_512_tiny_fp16.tflite` de
  https://github.com/navervision/mlsd, versão 453cafa09467d0272760578d35c1fda38e8895a5, sem alterações.
- **SHA-256:** e869f90601ffa263f21ac47e09ff0d65dc936d1aeb47126b8499d5504adfb100
- **Licença:** Apache License 2.0 ([texto](LICENSE-Apache-2.0.txt)), Copyright 2021-present NAVER Corp.
- **Entrada:** 512 × 512 × 4 (vermelho, verde e azul, de 0 a 255, e um valor sempre 1). **Saídas:** o meio de até 200
  linhas em uma grade de 256 × 256, a certeza de cada uma e, para cada ponto da grade, onde ficam as duas pontas.

## floor_plan.tflite

- **O que faz:** em uma planta baixa em tons de cinza, diz quais pontos são parede, porta e janela.
- **Origem:** treinada para este app somente com plantas desenhadas por computador, em muitos estilos. Nenhuma planta
  de usuário ou de terceiros entrou no treino. A primeira parte da rede é a MobileNetV2 com os pesos iniciais ImageNet
  distribuídos pelo Keras (https://keras.io/api/applications/mobilenet/), Apache License 2.0.
- **Entrada:** 768 × 768 × 1 (0 é preto e 255 é branco). **Saída:** 768 × 768 × 3 (parede, porta e janela, de 0 a 1).

## text_finder.onnx, text_reader.onnx e text_characters.txt

- **O que fazem:** o primeiro encontra as linhas de texto da planta e o segundo lê cada uma; o terceiro é a lista de
  caracteres que o segundo conhece.
- **Origem:** PP-OCRv4 (PaddleOCR, https://github.com/PaddlePaddle/PaddleOCR), na conversão para ONNX distribuída no
  pacote `rapidocr-onnxruntime` 1.4.4 (https://github.com/RapidAI/RapidOCR).
- **Alterações:** a entrada passou a ter tamanho fixo (1408 × 1408 no primeiro e 320 × 48 no segundo) e os cálculos
  constantes foram resolvidos com o `onnxsim`, porque o OpenCV não aceita os tamanhos variáveis. Os pesos são os mesmos.
- **SHA-256 dos originais:** `ch_PP-OCRv4_det_infer.onnx`
  d2a7720d45a54257208b1e13e36a8479894cb74155a5efe29462512d42f49da9 e `ch_PP-OCRv4_rec_infer.onnx`
  48fc40f24f6d2a207a2b1091d3437eb3cc3eb6b676dc3ef9c37384005483683b
- **Licença:** Apache License 2.0 ([texto](LICENSE-Apache-2.0.txt)).

## piece_encoder.tflite e piece_decoder.tflite

- **O que fazem:** acham as peças do contador. O primeiro olha a imagem inteira uma vez; o segundo responde, para cada
  ponto perguntado, qual objeto está nele.
- **Origem:** MobileSAM (Kyung Hee University), a partir dos pesos originais `weights/mobile_sam.pt` de
  https://github.com/ChaoningZhang/MobileSAM, versão f706ad9c4eb7f219c00d9050e46328518ffb65d2
  (SHA-256 6dbb90523a35330fedd7f1d3dfc66f995213d81b29a5ca8108dbcdd4e37d6c2f).
- **Conversão:** feita para este app com litert-torch 0.12.0 e pesos em 16 bits. A entrada passou de 1024 × 1024 para
  768 × 1024, a forma da tela do celular, com as posições da parte usada. O segundo modelo recebe um ponto só e devolve
  duas das quatro respostas originais: a mais provável e a maior.
- **SHA-256:** piece_encoder 2923834114357d60575a4b88f1c11a1544f778942453286c4dfec8f17645e95e;
  piece_decoder 95eb23c1c0dc305b63868bd36188f5e16150db9f202756ab4d7a22941545cd29
- **Licença:** Apache License 2.0 ([texto](LICENSE-Apache-2.0.txt)), a mesma dos pesos originais.
- **Entradas e saídas:** o primeiro recebe 1 × 1024 × 768 × 3 (vermelho, verde e azul, de 0 a 1; o que a foto não ocupa
  leva a cor 0,485 / 0,456 / 0,406) e devolve 1 × 256 × 64 × 48. O segundo recebe esse resultado e o ponto, em pixels da
  entrada, e devolve duas máscaras de 256 × 192 (acima de zero é o objeto) e a qualidade de cada uma.

Os modelos rodam no aparelho; nenhuma imagem é enviada.
