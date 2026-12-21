/*
 * Copyright (c) 2024, Shannon Booth <shannon@serenityos.org>
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

//! ScreenOrientation, https://w3c.github.io/screen-orientation/#screenorientation-interface

use core::ffi::c_void;
use core::ptr::NonNull;

use ak::Utf16String;
use libjs_rust::api::{Gc, Realm, Trace, Vm};

use crate::bindings::cpp_cell::CppCell;
use crate::bindings::event_target::{CppEventTarget, GetTheParent};
use crate::bindings::interface::{Ref, Wrappable, allocate};
use crate::bindings::world::{self, BrandedCallContext, StoredPromise};
use crate::bindings::{Exception, WebIdlResult};

/// The enumeration OrientationType of CSS/ScreenOrientation.idl.
// Android's r#type() reads the host orientation and constructs every variant, so upstream's stub-era
// #[expect(dead_code)] is unfulfilled here and is an error under -D warnings.
#[derive(Clone, Copy, Eq, PartialEq)]
pub(crate) enum OrientationType {
    PortraitPrimary,
    PortraitSecondary,
    LandscapePrimary,
    LandscapeSecondary,
}

/// The enumeration OrientationLockType of CSS/ScreenOrientation.idl.
#[derive(Clone, Copy, Eq, PartialEq)]
pub(crate) enum OrientationLockType {
    Any,
    Natural,
    Landscape,
    Portrait,
    PortraitPrimary,
    PortraitSecondary,
    LandscapePrimary,
    LandscapeSecondary,
}

// https://w3c.github.io/screen-orientation/#screenorientation-interface
#[derive(Trace)]
pub(crate) struct ScreenOrientation {
    event_target: CppEventTarget,
    realm: Gc<Realm>,
    window: CppCell,
}

unsafe extern "C" {
    fn web_css_screen_orientation(window: *mut c_void) -> u8;
    fn web_css_screen_orientation_lock(window: *mut c_void, lock_type: u8) -> u8;
    fn web_css_screen_orientation_unlock(window: *mut c_void);
}

impl Wrappable for ScreenOrientation {
    fn relevant_realm(&self) -> Option<Gc<Realm>> {
        Some(self.realm)
    }

    fn cpp_parent(&self) -> Option<NonNull<c_void>> {
        self.event_target.as_cpp_parent()
    }
}

impl GetTheParent for ScreenOrientation {
    fn get_the_parent(&self) -> Option<CppEventTarget> {
        None
    }
}

impl ScreenOrientation {
    pub(crate) fn create(vm: &Vm, realm: Gc<Realm>, window: CppCell) -> Ref<Self> {
        let object = allocate(vm, |_| ScreenOrientation {
            event_target: CppEventTarget::new(),
            realm,
            window,
        });
        object.event_target.set_owner(object);
        object
    }

    // https://w3c.github.io/screen-orientation/#lock-method
    pub(crate) fn lock<'w>(
        &self,
        cx: &mut BrandedCallContext<'w>,
        orientation: OrientationLockType,
    ) -> WebIdlResult<world::Promise<'w>> {
        let lock_type = match orientation {
            OrientationLockType::Any => 0,
            OrientationLockType::Natural => 1,
            OrientationLockType::Landscape => 2,
            OrientationLockType::Portrait => 3,
            OrientationLockType::PortraitPrimary => 4,
            OrientationLockType::PortraitSecondary => 5,
            OrientationLockType::LandscapePrimary => 6,
            OrientationLockType::LandscapeSecondary => 7,
        };
        // Android port: the host (Android UI) asks the system to change the activity orientation. SAFETY: The window is
        // live for as long as the Screen that owns this ScreenOrientation.
        let accepted = unsafe { web_css_screen_orientation_lock(self.window.as_ptr(), lock_type) } != 0;
        if !accepted {
            return Err(Exception::Dom(
                "NotSupportedError",
                Utf16String::from_utf8("ScreenOrientation::lock() не поддерживается хостом"),
            ));
        }
        // Upstream 2026.51: world::Promise of the world of the call. The old create_resolved_promise(cx.vm(), realm, value)
        // is replaced by StoredPromise::create_resolved(...).load(cx).
        Ok(StoredPromise::create_resolved(cx.vm(), self.realm, true).load(cx))
    }

    // https://w3c.github.io/screen-orientation/#unlock-method
    pub(crate) fn unlock(&self, _: &BrandedCallContext<'_>) -> WebIdlResult<()> {
        // SAFETY: The window is live, and the host only resets the activity orientation.
        unsafe { web_css_screen_orientation_unlock(self.window.as_ptr()) };
        Ok(())
    }

    // https://w3c.github.io/screen-orientation/#type-attribute
    pub(crate) fn r#type(&self, _: &BrandedCallContext<'_>) -> WebIdlResult<OrientationType> {
        // SAFETY: The window is live, and the helper only reads the page's screen area.
        let orientation = unsafe { web_css_screen_orientation(self.window.as_ptr()) };
        Ok(match orientation {
            1 => OrientationType::PortraitSecondary,
            2 => OrientationType::LandscapePrimary,
            3 => OrientationType::LandscapeSecondary,
            _ => OrientationType::PortraitPrimary,
        })
    }

    // https://w3c.github.io/screen-orientation/#angle-attribute
    pub(crate) fn angle(&self, _: &BrandedCallContext<'_>) -> WebIdlResult<u16> {
        // SAFETY: The window is live, and the helper only reads the page's screen area.
        let orientation = unsafe { web_css_screen_orientation(self.window.as_ptr()) };
        Ok(match orientation {
            1 => 180,
            2 => 90,
            3 => 270,
            _ => 0,
        })
    }
}
