# Modelos de IA

## magic_touch.tflite

- **O que faz:** a partir de um ponto na imagem, separa o objeto que está nele.
- **Origem:** MediaPipe Interactive Segmenter (MagicTouch), Google. Baixado sem alterações de
  https://storage.googleapis.com/mediapipe-models/interactive_segmenter/magic_touch/float32/1/magic_touch.tflite
- **SHA-256:** e24338a717c1b7ad8d159666677ef400babb7f33b8ad60c4d96db4ecf694cd25
- **Licença:** Apache License 2.0 ([texto](LICENSE-Apache-2.0.txt)), segundo o cartão do modelo:
  https://storage.googleapis.com/mediapipe-assets/Model%20Card%20MagicTouch.pdf
- **Entrada:** 512 × 512 × 4 (vermelho, verde, azul e o ponto tocado, de 0 a 1). **Saída:** 512 × 512, de 0 a 1.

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
