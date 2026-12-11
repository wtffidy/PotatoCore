-- PotatoCore NuclearCraft: one installer for both computers.
-- On the reactor computer, starts telemetry and local safety watcher.
-- On the monitor computer, starts the remote display receiver.

local reactor = peripheral.find("nc_fission_reactor")

if reactor then
    if not fs.exists("/reactor.lua") or not fs.exists("/safety.lua") then
        printError("Missing reactor.lua or safety.lua. Install the full NuclearCraft package.")
        return
    end

    parallel.waitForAll(
        function() shell.run("/reactor.lua") end,
        function() shell.run("/safety.lua") end
    )
else
    if not fs.exists("/monitor.lua") then
        printError("Missing monitor.lua. Install the full NuclearCraft package.")
        return
    end

    shell.run("/monitor.lua")
end
