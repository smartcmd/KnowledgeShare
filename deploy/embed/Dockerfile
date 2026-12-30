FROM python:3.12-slim
WORKDIR /service
ENV OMP_NUM_THREADS=1 RAYON_NUM_THREADS=1 OPENBLAS_NUM_THREADS=1
RUN pip install --no-cache-dir numpy==2.2.6 onnxruntime==1.22.1 tokenizers==0.21.4
COPY fetch.py .
RUN python fetch.py
COPY api.py .
USER 10001
CMD ["python","api.py"]
