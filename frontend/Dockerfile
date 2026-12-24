# syntax=docker/dockerfile:1
# The website for the public demo: built with Vite, served by Caddy, which also makes the HTTPS certificate.
FROM node:22-alpine AS build
WORKDIR /src
COPY package.json package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY . .
ARG VITE_DEMO=true
ARG VITE_DEMO_PASSWORD
ARG VITE_STRIPE_PUBLISHABLE_KEY
RUN npm run build

FROM caddy:2-alpine
COPY --from=build /src/dist /srv
