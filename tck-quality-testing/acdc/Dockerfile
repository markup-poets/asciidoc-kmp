# syntax=docker/dockerfile:1
# Builds acdc (https://github.com/nlopes/acdc, by Norberto Lopes, MIT OR Apache-2.0)
# at the commit pinned in acdc-pin.txt and turns its parser fixtures into test cases
# in the layout of the official AsciiDoc TCK. acdc is compiled and run only inside
# this image; none of its code or fixtures is stored in the asciidoc-kmp repository.
#
# Build: scripts/sync-acdc-fixtures.sh (passes ACDC_COMMIT from acdc-pin.txt)

FROM rust:1-slim-bookworm AS build
ARG ACDC_COMMIT
RUN apt-get update \
 && apt-get install -y --no-install-recommends git ca-certificates \
 && rm -rf /var/lib/apt/lists/*
WORKDIR /src
RUN test -n "$ACDC_COMMIT" \
 && git init -q . \
 && git remote add origin https://github.com/nlopes/acdc.git \
 && git fetch -q --depth 1 origin "$ACDC_COMMIT" \
 && git checkout -q --detach FETCH_HEAD \
 && test "$(git rev-parse HEAD)" = "$ACDC_COMMIT"
RUN --mount=type=cache,target=/usr/local/cargo/registry \
    --mount=type=cache,target=/src/target \
    cargo build --release --locked -p acdc-cli --no-default-features --features tck \
 && cp target/release/acdc /usr/local/bin/acdc

FROM build AS convert
ARG ACDC_COMMIT
RUN apt-get update \
 && apt-get install -y --no-install-recommends jq \
 && rm -rf /var/lib/apt/lists/*
COPY convert-fixtures.sh /convert-fixtures.sh
RUN sh /convert-fixtures.sh /src/acdc-parser/fixtures/tests /acdc "$ACDC_COMMIT" \
 && cp /src/LICENSE /acdc/LICENSE

# Final image: the acdc binary (for later timing comparisons) and the converted cases.
FROM debian:bookworm-slim
ARG ACDC_COMMIT
LABEL org.opencontainers.image.source="https://github.com/nlopes/acdc" \
      org.opencontainers.image.revision="$ACDC_COMMIT" \
      org.opencontainers.image.licenses="MIT OR Apache-2.0" \
      org.opencontainers.image.description="acdc built at a pinned commit, with its parser fixtures as AsciiDoc TCK cases"
COPY --from=build /usr/local/bin/acdc /usr/local/bin/acdc
COPY --from=convert /acdc /acdc
ENTRYPOINT ["acdc"]
