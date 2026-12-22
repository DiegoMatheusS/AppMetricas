# Modelos de IA

## magic_touch.tflite

- **O que faz:** a partir de um ponto na imagem, separa o objeto que está nele.
- **Origem:** MediaPipe Interactive Segmenter (MagicTouch), Google. Baixado sem alterações de
  https://storage.googleapis.com/mediapipe-models/interactive_segmenter/magic_touch/float32/1/magic_touch.tflite
- **SHA-256:** e24338a717c1b7ad8d159666677ef400babb7f33b8ad60c4d96db4ecf694cd25
- **Licença:** Apache License 2.0 ([texto](LICENSE-Apache-2.0.txt)), segundo o cartão do modelo:
  https://storage.googleapis.com/mediapipe-assets/Model%20Card%20MagicTouch.pdf
- **Entrada:** 512 × 512 × 4 (vermelho, verde, azul e o ponto tocado, de 0 a 1). **Saída:** 512 × 512, de 0 a 1.

O modelo roda no aparelho; nenhuma imagem é enviada.
