-- PotatoCore NuclearCraft: start monitor and safety watcher together.
-- Both programs are kept separate so a monitor redraw error cannot stop heat checks.

if not fs.exists("/reactor.lua") then
    printError("reactor.lua is missing. Install the NuclearCraft package first.")
    return
end

if not fs.exists("/safety.lua") then
    printError("safety.lua is missing. Install the NuclearCraft package first.")
    return
end

parallel.waitForAll(
    function() shell.run("/reactor.lua") end,
    function() shell.run("/safety.lua") end
)
