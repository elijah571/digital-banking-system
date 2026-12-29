FROM alpine:3.23
RUN apk add --no-cache bash curl jq busybox-extras
COPY keeper.sh sample-card.png sample-face.webm /
USER nobody
CMD ["bash", "/keeper.sh"]
