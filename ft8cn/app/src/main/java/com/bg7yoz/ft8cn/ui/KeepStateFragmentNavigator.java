package com.bg7yoz.ft8cn.ui;

/**
 * 한국어판: 하단 탭을 오갈 때 화면(프래그먼트)을 지우지 않고 숨겼다 보여 주는
 * 프래그먼트 내비게이터.
 *
 * 기본 FragmentNavigator 는 탭을 바꿀 때마다 이전 프래그먼트를 지우고(replace) 새 프래그먼트를
 * 처음부터 만든다. 그래서 설정·디코드·스펙트럼처럼 화면이 무거운 탭을 오갈 때마다 레이아웃을
 * 다시 부풀리고 목록·DB를 다시 읽느라 하얀 빈 화면이 남았다.
 *
 * 이 내비게이터는 화면을 처음 한 번만 만들고, 탭을 바꿀 때는
 *  - 새 화면을 add(또는 이미 있으면 show)
 *  - 나머지 화면은 hide
 * 만 한다. 그래서 두 번째부터는 즉시 바뀌고, 각 화면의 목록·스크롤 위치·검색 조건도 그대로 남는다.
 *
 * 주의: 프래그먼트를 지우지 않으므로 화면(Observer)은 getViewLifecycleOwner() 로 등록되어야 한다.
 * (이 앱의 탭 화면은 모두 그렇게 되어 있다)
 */

import android.content.Context;
import android.os.Bundle;
import android.util.Log;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.fragment.app.FragmentTransaction;
import androidx.navigation.NavBackStackEntry;
import androidx.navigation.NavDestination;
import androidx.navigation.NavOptions;
import androidx.navigation.Navigator;
import androidx.navigation.fragment.FragmentNavigator;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Navigator.Name("fragment")
public class KeepStateFragmentNavigator extends FragmentNavigator {
    private static final String TAG = "KeepStateFragmentNav";

    private final Context context;
    private final FragmentManager fragmentManager;
    private final int containerId;
    //만들어 둔 화면들(아직 붙는 중인 것도 포함) — 탭을 매우 빠르게 두 번 바꿔도 두 화면이 같이 보이지 않게
    private final Map<String, Fragment> fragmentsByTag = new LinkedHashMap<>();

    public KeepStateFragmentNavigator(@NonNull Context context
            , @NonNull FragmentManager fragmentManager, int containerId) {
        super(context, fragmentManager, containerId);
        this.context = context;
        this.fragmentManager = fragmentManager;
        this.containerId = containerId;
    }

    @Override
    public void navigate(@NonNull List<NavBackStackEntry> entries
            , @Nullable NavOptions navOptions
            , @Nullable Navigator.Extras navigatorExtras) {
        if (entries.isEmpty()) {
            return;
        }
        if (fragmentManager.isStateSaved()) {
            Log.i(TAG, "navigate() 무시: 프래그먼트 상태가 이미 저장되었습니다");
            return;
        }
        for (NavBackStackEntry entry : entries) {
            showEntry(entry, navigatorExtras);
            getState().push(entry);
        }
    }

    @Override
    public void onLaunchSingleTop(@NonNull NavBackStackEntry backStackEntry) {
        if (fragmentManager.isStateSaved()) {
            return;
        }
        showEntry(backStackEntry, null);
        getState().onLaunchSingleTop(backStackEntry);
    }

    /**
     * 한 화면을 보이게 한다. 같은 칸의 다른 화면은 지우지 않고 숨기기만 한다.
     *
     * @param entry           보일 화면의 백스택 항목
     * @param navigatorExtras 공유 요소(사용하지 않으면 null)
     */
    private void showEntry(@NonNull NavBackStackEntry entry
            , @Nullable Navigator.Extras navigatorExtras) {
        String tag = entry.getId();
        Fragment target = findFragment(tag);

        FragmentTransaction transaction = fragmentManager.beginTransaction();
        transaction.setReorderingAllowed(true);//숨기기→보이기 순서를 한 번에 처리해 깜빡임을 줄인다

        //같은 칸에 붙어 있는(또는 붙는 중인) 다른 화면은 숨긴다(지우지 않는다)
        for (Fragment fragment : collectTabFragments()) {
            if (fragment == target || fragment.getId() != containerId) {
                continue;
            }
            if (fragment.isHidden() || fragment.isRemoving()) {
                continue;
            }
            transaction.hide(fragment);
        }

        if (target == null) {
            NavDestination destination = entry.getDestination();
            if (!(destination instanceof Destination)) {
                Log.e(TAG, "프래그먼트 목적지가 아닙니다: " + destination);
                return;
            }
            String className = ((Destination) destination).getClassName();
            if (className.charAt(0) == '.') {
                className = context.getPackageName() + className;
            }
            Bundle args = entry.getArguments();
            target = fragmentManager.getFragmentFactory()
                    .instantiate(context.getClassLoader(), className);
            target.setArguments(args);
            fragmentsByTag.put(tag, target);
            transaction.add(containerId, target, tag);
        } else if (target.isHidden()) {
            transaction.show(target);
        }

        if (navigatorExtras instanceof FragmentNavigator.Extras) {
            for (Map.Entry<View, String> sharedElement
                    : ((FragmentNavigator.Extras) navigatorExtras).getSharedElements().entrySet()) {
                transaction.addSharedElement(sharedElement.getKey(), sharedElement.getValue());
            }
        }

        transaction.setPrimaryNavigationFragment(target);
        if (!transaction.isEmpty()) {
            transaction.commit();
        }
    }

    @Override
    public void popBackStack(@NonNull NavBackStackEntry popUpTo, boolean savedState) {
        if (fragmentManager.isStateSaved()) {
            Log.i(TAG, "popBackStack() 무시: 프래그먼트 상태가 이미 저장되었습니다");
            return;
        }
        List<NavBackStackEntry> before = getNavigatorBackStack();
        int index = indexOf(before, popUpTo);
        if (index < 0) {
            //이 내비게이터의 백스택에 없는 항목이면 아무것도 지우지 않는다.
            Log.i(TAG, "popBackStack() 무시: 백스택에서 항목을 찾지 못했습니다");
            return;
        }
        //프레임워크 기본(FragmentNavigator)과 같게, 넘겨받은 항목(popUpTo)부터
        //  그 위로 쌓인 화면을 모두 지운다. 넘겨받은 항목은 '남길 화면'이 아니라 '지울 첫 화면'이다.
        List<NavBackStackEntry> removed = new ArrayList<>(before.subList(index, before.size()));

        getState().pop(popUpTo, savedState);

        List<NavBackStackEntry> after = getNavigatorBackStack();
        Fragment showTarget = null;
        if (!after.isEmpty()) {
            NavBackStackEntry top = after.get(after.size() - 1);
            showTarget = findFragment(top.getId());
        }

        FragmentTransaction transaction = fragmentManager.beginTransaction();
        transaction.setReorderingAllowed(true);
        for (NavBackStackEntry entry : removed) {
            if (entry == null) {
                continue;
            }
            String tag = entry.getId();
            Fragment fragment = findFragment(tag);
            fragmentsByTag.remove(tag);
            if (fragment != null && fragment != showTarget) {
                transaction.remove(fragment);//위로 쌓였던 화면만 지운다(아래 화면은 숨긴 채로 남긴다)
            }
        }
        if (showTarget != null) {
            transaction.show(showTarget);
            transaction.setPrimaryNavigationFragment(showTarget);
        }
        if (!transaction.isEmpty()) {
            transaction.commit();
        }
    }

    /**
     * 태그로 화면을 찾는다. 아직 붙는 중(commit 뒤 실행 전)인 화면도 찾는다.
     */
    @Nullable
    private Fragment findFragment(@NonNull String tag) {
        Fragment fragment = fragmentManager.findFragmentByTag(tag);
        if (fragment != null) {
            return fragment;
        }
        return fragmentsByTag.get(tag);
    }

    /**
     * 이 칸에 붙어 있거나 붙는 중인 화면들
     */
    @NonNull
    private List<Fragment> collectTabFragments() {
        Set<Fragment> fragments = new LinkedHashSet<>(fragmentManager.getFragments());
        fragments.addAll(fragmentsByTag.values());
        return new ArrayList<>(fragments);
    }

    /**
     * 이 내비게이터가 지금 들고 있는 백스택 항목 목록
     */
    private List<NavBackStackEntry> getNavigatorBackStack() {
        return getState().getBackStack().getValue();
    }

    private static int indexOf(List<NavBackStackEntry> entries, NavBackStackEntry target) {
        for (int i = entries.size() - 1; i >= 0; i--) {
            if (entries.get(i) == target) {
                return i;
            }
        }
        return -1;
    }
}
