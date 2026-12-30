from urllib.request import urlretrieve
base = "https://huggingface.co/Xenova/bge-small-zh-v1.5/resolve/75c43b069aac4d136ba6bc1122f995fedcfd2781/"
urlretrieve(base+"tokenizer.json", "tokenizer.json")
urlretrieve(base+"onnx/model_quantized.onnx", "model.onnx")
