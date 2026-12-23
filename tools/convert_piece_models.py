"""Makes the two models of the piece counter from the original weights of MobileSAM.

    git clone https://github.com/ChaoningZhang/MobileSAM
    pip install torch timm litert-torch==0.12.0
    python tools/convert_piece_models.py MobileSAM app/src/main/assets/models

MobileSAM is licensed under the Apache License 2.0. What changes here: the input is 768 by 1024, the
shape of the screen of a phone, instead of 1024 by 1024; the second model takes a single point and
gives only two of the four answers; the weights are stored with 16 bits.
"""
import math
import sys
import tempfile
from pathlib import Path

import litert_torch
import torch
from litert_quantizer import qtyping, quantizer

WIDTH, HEIGHT = 768, 1024
# The original places the points in a square of this side.
SQUARE = 1024
PATCH = 16
ROWS, COLUMNS = HEIGHT // PATCH, WIDTH // PATCH
# The most likely thing at the point and the largest one that makes sense.
ANSWERS = (0, 3)


class Encoder(torch.nn.Module):
    """Picture in RGB, from 0 to 1, to what the decoder needs to know about it."""

    def __init__(self, sam):
        super().__init__()
        from mobile_sam.modeling import TinyViT
        self.eyes = TinyViT(
            img_size=(HEIGHT, WIDTH), in_chans=3, num_classes=1000, embed_dims=[64, 128, 160, 320],
            depths=[2, 2, 6, 2], num_heads=[2, 4, 5, 10], window_sizes=[7, 7, 14, 7], mlp_ratio=4.0,
            drop_rate=0.0, drop_path_rate=0.0, use_checkpoint=False, mbconv_expand_ratio=4.0,
            local_conv_size=3, layer_lr_decay=0.8)
        self.eyes.load_state_dict(sam.image_encoder.state_dict())
        self.register_buffer("mean", sam.pixel_mean.view(1, 3, 1, 1) / 255)
        self.register_buffer("deviation", sam.pixel_std.view(1, 3, 1, 1) / 255)

    def forward(self, picture):
        x = self.eyes.patch_embed((picture.permute(0, 3, 1, 2) - self.mean) / self.deviation)
        for layer in self.eyes.layers:
            x = layer(x)
        return self.eyes.neck(x.reshape(1, ROWS, COLUMNS, 320).permute(0, 3, 1, 2))


class Decoder(torch.nn.Module):
    """What the encoder saw and a point, in pixels of the picture, to the shape of what is there."""

    def __init__(self, sam):
        super().__init__()
        self.mind = sam.mask_decoder
        prompt = sam.prompt_encoder
        self.register_buffer("waves", prompt.pe_layer.positional_encoding_gaussian_matrix.clone())
        self.register_buffer("places", prompt.get_dense_pe().detach()[:, :, :ROWS, :COLUMNS].clone())
        self.register_buffer("point", prompt.point_embeddings[1].weight.detach().clone())
        self.register_buffer("no_point", prompt.not_a_point_embed.weight.detach().clone())
        self.register_buffer("no_mask", prompt.no_mask_embed.weight.detach().reshape(1, -1, 1, 1).clone())
        self.register_buffer("tokens", torch.cat([self.mind.iou_token.weight, self.mind.mask_tokens.weight]).detach().clone())

    def forward(self, seen, point):
        angle = (2 * ((point + 0.5) / SQUARE) - 1) @ self.waves * (2 * math.pi)
        asked = torch.cat([torch.sin(angle), torch.cos(angle)], -1) + self.point
        tokens = torch.cat([self.tokens.unsqueeze(0), asked.unsqueeze(1), self.no_point.unsqueeze(0)], 1)
        state, features = self.mind.transformer(seen + self.no_mask, self.places, tokens)
        features = self.mind.output_upscaling(features.transpose(1, 2).reshape(1, 256, ROWS, COLUMNS))
        filters = torch.stack([self.mind.output_hypernetworks_mlps[i](state[:, 1 + i, :]) for i in ANSWERS], 1)
        rows, columns = features.shape[-2:]
        shapes = (filters @ features.reshape(1, -1, rows * columns)).reshape(1, len(ANSWERS), rows, columns)
        return shapes, self.mind.iou_prediction_head(state[:, 0, :])[:, ::3]


def save(model, example, path):
    """Converts the model and stores its weights with 16 bits; the calculations continue with 32."""
    with tempfile.TemporaryDirectory() as folder:
        full = Path(folder) / "full.tflite"
        litert_torch.convert(model.eval(), example).export(str(full))
        reducer = quantizer.Quantizer(str(full))
        reducer.update_quantization_recipe(
            regex=".*", operation_name=qtyping.TFLOperationName.ALL_SUPPORTED, algorithm_key="float_casting",
            op_config=qtyping.OpQuantizationConfig(
                weight_tensor_config=qtyping.TensorQuantizationConfig(num_bits=16, dtype=qtyping.TensorDataType.FLOAT),
                compute_precision=qtyping.ComputePrecision.FLOAT, explicit_dequantize=True))
        reducer.quantize().export_model(str(path), overwrite=True)


def main(source, target):
    sys.path.insert(0, source)
    from mobile_sam import sam_model_registry
    sam = sam_model_registry["vit_t"](checkpoint=None)
    sam.load_state_dict(torch.load(Path(source) / "weights/mobile_sam.pt", map_location="cpu", weights_only=True))
    sam.eval()
    with torch.no_grad():
        save(Encoder(sam), (torch.rand(1, HEIGHT, WIDTH, 3),), Path(target) / "piece_encoder.tflite")
        save(Decoder(sam), (torch.rand(1, 256, ROWS, COLUMNS), torch.rand(1, 2) * SQUARE), Path(target) / "piece_decoder.tflite")


if __name__ == "__main__":
    main(*sys.argv[1:])
