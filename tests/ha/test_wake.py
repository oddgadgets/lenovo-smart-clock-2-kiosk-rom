"""Wake-up light: the clock pushes start/cancel, the integration fades the chosen HA lights."""

from __future__ import annotations

from homeassistant.core import HomeAssistant
from homeassistant.data_entry_flow import FlowResultType

from pytest_homeassistant_custom_component.common import async_mock_service

from .test_init import _setup


async def _hook(hass, entry, hass_client_no_auth, value: str) -> None:
    client = await hass_client_no_auth()
    resp = await client.post(f"/api/webhook/{entry.data['webhook_id']}", json={"type": "wake_light", "value": value})
    assert resp.status == 200
    await hass.async_block_till_done()


async def test_wake_settings_entities(hass: HomeAssistant, mock_clock, config_entry) -> None:
    await _setup(hass, config_entry)
    assert hass.states.get("select.smart_clock_2_ab12_wake_up_light").state == "both"
    assert hass.states.get("number.smart_clock_2_ab12_wake_up_light_fade_length").state == "20.0"  # unset = default
    assert hass.states.get("number.smart_clock_2_ab12_wake_up_light_dock_limit").state == "4.0"

    await hass.services.async_call(
        "number", "set_value", {"entity_id": "number.smart_clock_2_ab12_wake_up_light_fade_length", "value": 30},
        blocking=True,
    )
    q = [c for c in mock_clock.mock_calls if c[0] == "POST" and "/api/settings" in str(c[1])][-1][1].query
    assert (q["key"], q["value"]) == ("kioskclock_wake_minutes", "30")


async def test_options_pick_lights(hass: HomeAssistant, mock_clock, config_entry) -> None:
    await _setup(hass, config_entry)
    result = await hass.config_entries.options.async_init(config_entry.entry_id)
    assert result["type"] is FlowResultType.FORM
    result = await hass.config_entries.options.async_configure(
        result["flow_id"], {"wake_lights": ["light.bedroom"], "wake_max_pct": 60}
    )
    assert result["type"] is FlowResultType.CREATE_ENTRY
    assert config_entry.options == {"wake_lights": ["light.bedroom"], "wake_max_pct": 60}


async def test_fade_and_cancel(hass: HomeAssistant, mock_clock, config_entry, hass_client_no_auth) -> None:
    config_entry.add_to_hass(hass)
    hass.config_entries.async_update_entry(config_entry, options={"wake_lights": ["light.bedroom"], "wake_max_pct": 60})
    await _setup(hass, config_entry)
    hass.states.async_set("light.bedroom", "off", {"supported_features": 32})
    on: list = []
    off = async_mock_service(hass, "light", "turn_off")

    async def turn_on(call):  # behaves like a real light: it is on afterwards
        on.append(call)
        old = hass.states.get("light.bedroom")
        hass.states.async_set("light.bedroom", "on", old.attributes if old else {})

    hass.services.async_register("light", "turn_on", turn_on)

    # A 1 s fade: starts at 1 %, ends at the 60 % limit, with transitions on the way.
    await _hook(hass, config_entry, hass_client_no_auth, "start:1")
    task = config_entry.runtime_data.wake._task
    await task
    pcts = [c.data["brightness_pct"] for c in on]
    assert pcts[0] == 1 and pcts[-1] == 60 and pcts == sorted(pcts)
    assert "transition" in on[0].data and "transition" not in on[-1].data

    # Cancelled mid-fade (alarm skipped): a light that was off goes off again.
    hass.states.async_set("light.bedroom", "off", {"supported_features": 0})
    await _hook(hass, config_entry, hass_client_no_auth, "start:600")
    await _hook(hass, config_entry, hass_client_no_auth, "cancel")
    assert off and off[-1].data["entity_id"] == ["light.bedroom"]


def _real_lights(hass: HomeAssistant, broken: str = "") -> list:
    """turn_on like real lights: they are on at the asked brightness afterwards; one may fail."""
    from homeassistant.exceptions import HomeAssistantError
    on: list = []

    async def turn_on(call):
        entity_id = call.data["entity_id"]
        if entity_id == broken:
            raise HomeAssistantError("light not responding")
        on.append(call)
        old = hass.states.get(entity_id)
        hass.states.async_set(entity_id, "on", {**(old.attributes if old else {}),
                                                "brightness": round(call.data["brightness_pct"] * 255 / 100)})

    hass.services.async_register("light", "turn_on", turn_on)
    return on


async def test_fade_leaves_a_brighter_light_alone(hass: HomeAssistant, mock_clock, config_entry,
                                                  hass_client_no_auth) -> None:
    """A light already on at 80 % is not dimmed to 1 % when the fade starts."""
    config_entry.add_to_hass(hass)
    hass.config_entries.async_update_entry(config_entry, options={"wake_lights": ["light.bedroom"], "wake_max_pct": 60})
    await _setup(hass, config_entry)
    hass.states.async_set("light.bedroom", "on", {"brightness": 204})
    on = _real_lights(hass)
    await _hook(hass, config_entry, hass_client_no_auth, "start:1")
    await config_entry.runtime_data.wake._task
    assert on == []
    assert hass.states.get("light.bedroom").attributes["brightness"] == 204


async def test_fade_stops_for_a_light_dimmed_by_hand(hass: HomeAssistant, mock_clock, config_entry,
                                                     hass_client_no_auth, monkeypatch) -> None:
    """Someone dims a light during the fade: the fade leaves that light to them."""
    from custom_components.kioskclock import wake
    config_entry.add_to_hass(hass)
    hass.config_entries.async_update_entry(config_entry, options={"wake_lights": ["light.bedroom"], "wake_max_pct": 100})
    await _setup(hass, config_entry)
    hass.states.async_set("light.bedroom", "off", {})
    on = _real_lights(hass)
    clock = iter([0, 0, 60, 90, 100])
    from types import SimpleNamespace
    # Only the wake module's clock and sleep: the event loop keeps the real ones.
    monkeypatch.setattr(wake, "time", SimpleNamespace(monotonic=lambda: next(clock, 200)))

    async def sleep(_):  # at 75 % (the fade has reached 50 %), someone dims it to 1 %
        if len(on) == 3:
            hass.states.async_set("light.bedroom", "on", {"brightness": 3})

    monkeypatch.setattr(wake, "asyncio", SimpleNamespace(sleep=sleep))
    await _hook(hass, config_entry, hass_client_no_auth, "start:120")
    await config_entry.runtime_data.wake._task
    assert [c.data["brightness_pct"] for c in on] == [1, 50, 75]
    assert hass.states.get("light.bedroom").attributes["brightness"] == 3


async def test_fade_goes_on_without_a_broken_light(hass: HomeAssistant, mock_clock, config_entry,
                                                   hass_client_no_auth) -> None:
    """One light that fails doesn't stop the others."""
    config_entry.add_to_hass(hass)
    hass.config_entries.async_update_entry(
        config_entry, options={"wake_lights": ["light.hall", "light.bedroom"], "wake_max_pct": 50})
    await _setup(hass, config_entry)
    hass.states.async_set("light.hall", "off", {})
    hass.states.async_set("light.bedroom", "off", {})
    on = _real_lights(hass, broken="light.hall")
    await _hook(hass, config_entry, hass_client_no_auth, "start:1")
    await config_entry.runtime_data.wake._task
    assert on and on[-1].data == {"entity_id": "light.bedroom", "brightness_pct": 50}
