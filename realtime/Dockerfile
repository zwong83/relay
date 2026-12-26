FROM elixir:1.18-alpine
WORKDIR /app
ENV MIX_ENV=prod
RUN mix local.hex --force && mix local.rebar --force
COPY mix.exs mix.lock ./
RUN mix deps.get --only prod && mix deps.compile
COPY lib/ ./lib/
RUN mix compile --warnings-as-errors && mix release
ENV HOME=/tmp
USER nobody
CMD ["_build/prod/rel/relay/bin/relay", "start"]
