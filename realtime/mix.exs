defmodule Relay.MixProject do
  use Mix.Project

  def project do
    [app: :relay, version: "0.1.0", elixir: "~> 1.18", deps: [{:bandit, "~> 1.6"}, {:plug, "~> 1.17"}]]
  end

  def application do
    [extra_applications: [:logger], mod: {Relay, []}]
  end
end
