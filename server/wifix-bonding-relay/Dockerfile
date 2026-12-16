FROM golang:1.22-alpine AS builder
WORKDIR /src
COPY go.mod *.go ./
RUN CGO_ENABLED=0 GOOS=linux go build -trimpath -ldflags="-s -w" -o /out/wifix-relay .

FROM alpine:3.20
RUN apk add --no-cache iproute2 iptables
COPY --from=builder /out/wifix-relay /usr/local/bin/wifix-relay
EXPOSE 51880/udp
ENTRYPOINT ["/usr/local/bin/wifix-relay"]
