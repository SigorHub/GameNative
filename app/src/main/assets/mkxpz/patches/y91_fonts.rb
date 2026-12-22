# encoding: utf-8
# Windows falls back to another font for a missing one; mkxp-z uses a built-in font without Korean or Japanese
# letters and draws boxes. Ask for the phone's own font (name in Y91_FONT) when the game's font is not there.
class Font
  Y91_FONT = ENV["Y91_FONT"].to_s.dup.force_encoding("UTF-8")

  def self.y91_name(name)
    return name if Y91_FONT.empty? || !Font.exist?(Y91_FONT)
    Array(name).any? { |n| Font.exist?(n.to_s) } ? name : Y91_FONT
  rescue StandardError
    name
  end

  class << self
    alias_method :y91_set_default_name, :default_name=
    def default_name=(name)
      y91_set_default_name(y91_name(name))
    end
  end

  alias_method :y91_initialize, :initialize
  def initialize(*args)
    args[0] = Font.y91_name(args[0]) if args[0]
    y91_initialize(*args)
  end

  alias_method :y91_set_name, :name=
  def name=(name)
    y91_set_name(Font.y91_name(name))
  end

  self.default_name = default_name
end
