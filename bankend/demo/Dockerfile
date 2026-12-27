FROM alpine:3.23
RUN apk add --no-cache bash curl jq busybox-extras
COPY keeper.sh /keeper.sh
USER nobody
CMD ["bash", "/keeper.sh"]
