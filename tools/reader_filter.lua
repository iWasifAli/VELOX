-- Some Pandoc releases keep GFM RawBlock/RawInline nodes even with -raw_html.
-- Display embedded markup literally. Only the reader template supplies active markup.
function RawBlock(node)
  return pandoc.CodeBlock(node.text)
end

function RawInline(node)
  return pandoc.Code(node.text)
end
