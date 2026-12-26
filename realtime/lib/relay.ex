defmodule Relay do
  use Application

  def start(_type, _args) do
    children = [
      {Registry, keys: :duplicate, name: Relay.Streams},
      {Bandit, plug: Relay.Router, port: 4312, ip: {0, 0, 0, 0}}
    ]

    Supervisor.start_link(children, strategy: :one_for_one)
  end
end

defmodule Relay.Router do
  use Plug.Router
  plug :match
  plug :dispatch

  get "/health" do
    send_resp(conn, 200, "ok")
  end

  get "/events/:topic" do
    Registry.register(Relay.Streams, topic, nil)

    conn
    |> put_resp_content_type("text/event-stream")
    |> put_resp_header("cache-control", "no-store")
    |> send_chunked(200)
    |> stream("data: refresh\n\n")
  end

  post "/refresh/:topic" do
    Registry.dispatch(Relay.Streams, topic, fn entries ->
      for {pid, _} <- entries, do: send(pid, :refresh)
    end)

    send_resp(conn, 204, "")
  end

  post "/typing/:topic" do
    Registry.dispatch(Relay.Streams, topic, fn entries ->
      for {pid, _} <- entries, do: send(pid, :typing)
    end)
    send_resp(conn, 204, "")
  end

  match _ do
    send_resp(conn, 404, "")
  end

  defp stream(conn, payload) do
    case chunk(conn, payload) do
      {:ok, conn} ->
        receive do
          :refresh -> stream(conn, "data: refresh\n\n")
          :typing -> stream(conn, "event: typing\ndata: refresh\n\n")
        after
          10_000 -> stream(conn, ": heartbeat\n\n")
        end

      {:error, _} ->
        conn
    end
  end
end
