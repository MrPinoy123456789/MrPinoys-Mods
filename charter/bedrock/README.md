# Charter items on Bedrock

`custom_mappings/charter.json` goes to `/config/Geyser-Fabric/custom_mappings/charter.json` on the server.
Geyser reads it only at startup.

## Why it exists

The Charter book, the Admin Book and the Greenhorn's Ribbon are plain paper with a custom
`item_model` (`writable_book`, `knowledge_book`, `lead`). Without this file, Bedrock players see
them as paper. A Bedrock trade window fills its slots from the inventory, and librarians and
other villagers buy paper, so the Charter got dragged into the trade slot. The server refuses
it there (`BoundItems.refusesSlot`), the client and server then disagree, and the trade jams
(reported 2026-11-09).

With this file, each item becomes its own Bedrock item (`charter:book` and the others), which no
trade asks for. Each uses a vanilla Bedrock icon (`book_writable`, `book_enchanted`, `lead`), so
no resource pack is needed.

## Rollback

Delete the file on the server and restart.
