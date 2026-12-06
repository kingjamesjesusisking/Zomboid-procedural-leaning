-- KINETIC Idles settings. No page of its own any more: driven by "Idle animations" in
-- Options > Mods > KINETIC Real Motion (KineticOptions.lua, KineticOpt.idles(): 1 off, 2 rare, 3 normal, 4 frequent).
KineticOpt = KineticOpt or {}
KineticOpt.listeners = KineticOpt.listeners or {}

local FREQ = { 0.5, 1.0, 2.0 } -- rare, normal, frequent

local function push()
    if not KineticIdles then return end -- Java module missing (ZombieBuddy)
    local level = (KineticOpt.idles and KineticOpt.idles()) or 4
    local on = level > 1
    local f = FREQ[level - 1] or 2.0
    local ok, err = pcall(KineticIdles.configure, on, f)
    if not ok then print("[KINETIC IDLE] options error: " .. tostring(err)) end
    -- v0.8.5: hands on the knees after running is gone for good (always off); holding wounds follows the option.
    ok, err = pcall(KineticIdles.configureReactions, false, on)
    if not ok then print("[KINETIC IDLE] options error: " .. tostring(err)) end
    ok, err = pcall(KineticIdles.configureStateIdles, on)
    if not ok then print("[KINETIC IDLE] options error: " .. tostring(err)) end
end

table.insert(KineticOpt.listeners, push)
Events.OnGameStart.Add(push)
