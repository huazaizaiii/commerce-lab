FROM public.ecr.aws/docker/library/node:24-bookworm-slim
ARG DBGATE_VERSION=7.3.7

RUN npm install --global --no-audit --no-fund "dbgate-serve@${DBGATE_VERSION}" \
    && install -d -o node -g node /home/node/.dbgate

USER node
ENV DATA_DIRECTORY=/home/node/.dbgate
EXPOSE 3000
CMD ["dbgate-serve"]
