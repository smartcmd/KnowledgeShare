"""Private CPU embedding API. Only the app network has access."""
import json
from http.server import BaseHTTPRequestHandler, HTTPServer
import numpy as np
import onnxruntime as ort
from tokenizers import Tokenizer

tok = Tokenizer.from_file("tokenizer.json")
tok.enable_padding()
tok.enable_truncation(max_length=512)
opt = ort.SessionOptions()
opt.intra_op_num_threads = 2
opt.inter_op_num_threads = 1
engine = ort.InferenceSession("model.onnx", opt, providers=["CPUExecutionProvider"])

class Handler(BaseHTTPRequestHandler):
    def do_POST(self):
        if self.path != "/v1/embeddings":
            return self.send_error(404)
        try:
            size = int(self.headers.get("Content-Length","0"))
            if not 0 < size < 200000:
                return self.send_error(413)
            batch = json.loads(self.rfile.read(size))["input"]
            if isinstance(batch,str):
                batch = [batch]
            if not 0 < len(batch) <= 16:
                return self.send_error(400)
            tokens = tok.encode_batch(batch)
            inputs = {field:np.array([getattr(t,key) for t in tokens],dtype=np.int64)
                      for field,key in [("input_ids","ids"),("attention_mask","attention_mask"),("token_type_ids","type_ids")]}
            vecs = engine.run(None,{arg.name:inputs[arg.name] for arg in engine.get_inputs()})[0][:,0,:]
            vecs /= np.maximum(np.linalg.norm(vecs,axis=1,keepdims=True),1e-9)
            data = [dict(object="embedding",index=i,embedding=x.tolist()) for i,x in enumerate(vecs)]
            count = sum(sum(t.attention_mask) for t in tokens)
            body = json.dumps(dict(object="list",model="bge-small-zh-v1.5",data=data,
                                   usage=dict(prompt_tokens=count,total_tokens=count))).encode()
        except (ValueError,KeyError,TypeError):
            return self.send_error(400)
        self.send_response(200)
        self.send_header("Content-Type","application/json")
        self.send_header("Content-Length",str(len(body)))
        self.end_headers()
        self.wfile.write(body)

HTTPServer(("0.0.0.0",8010),Handler).serve_forever()
