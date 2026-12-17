FROM public.ecr.aws/docker/library/node:24-bookworm-slim
WORKDIR /app
RUN mkdir /data && chown node:node /data
COPY package*.json ./
RUN npm ci --omit=dev --ignore-scripts --no-audit --no-fund
COPY *.mjs ./
COPY public ./public
USER node
CMD ["node","server.mjs"]
