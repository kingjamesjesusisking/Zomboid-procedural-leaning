-- KINETIC Wall Contact (addon): hand on walls. Visual only.
-- No page of its own any more: on unless "Idle animations" is Off in Options > Mods > KINETIC Real Motion
-- (also while walking along walls; never with an item in that hand).
require "ISUI/ISPanel"

KineticOpt = KineticOpt or {}
KineticOpt.listeners = KineticOpt.listeners or {}

local function push()
    if not KineticWall then return end
    local level = (KineticOpt.idles and KineticOpt.idles()) or 4
    local on = level > 1
    local ok, err = pcall(KineticWall.configure, on, on, false)
    if not ok then print("[KINETIC WALL] options error: " .. tostring(err)) end
end

table.insert(KineticOpt.listeners, push)
Events.OnGameStart.Add(push)

Events.OnPlayerUpdate.Add(function(player)
    if KineticWall then KineticWall.update(player) end
end)
