FROM node:24-slim
ENV NODE_ENV=production DB_PATH=/data/vankilapako.db PORT=5000
WORKDIR /app
COPY package.json ./
COPY src ./src
EXPOSE 5000
CMD ["node", "src/main.ts"]
