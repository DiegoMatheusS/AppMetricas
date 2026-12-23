# Modelos de IA

## magic_touch.tflite

- **O que faz:** a partir de um ponto na imagem, separa o objeto que está nele.
- **Origem:** MediaPipe Interactive Segmenter (MagicTouch), Google. Baixado sem alterações de
  https://storage.googleapis.com/mediapipe-models/interactive_segmenter/magic_touch/float32/1/magic_touch.tflite
- **SHA-256:** e24338a717c1b7ad8d159666677ef400babb7f33b8ad60c4d96db4ecf694cd25
- **Licença:** Apache License 2.0 ([texto](LICENSE-Apache-2.0.txt)), segundo o cartão do modelo:
  https://storage.googleapis.com/mediapipe-assets/Model%20Card%20MagicTouch.pdf
- **Entrada:** 512 × 512 × 4 (vermelho, verde, azul e o ponto tocado, de 0 a 1). **Saída:** 512 × 512, de 0 a 1.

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

Os modelos rodam no aparelho; nenhuma imagem é enviada.
