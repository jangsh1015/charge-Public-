package com.bg7yoz.ft8cn.ui;

/**
 * 한국어판: 하단 탭 화면을 지우지 않고 오가는 NavHostFragment.
 *
 * 내비게이션 그래프를 만들 때 기본 FragmentNavigator 대신 KeepStateFragmentNavigator 를 쓴다.
 * (main_activity.xml 의 FragmentContainerView android:name 을 이 클래스로 바꿔 두었다)
 */

import android.view.View;

import androidx.annotation.NonNull;
import androidx.navigation.Navigator;
import androidx.navigation.fragment.FragmentNavigator;
import androidx.navigation.fragment.NavHostFragment;

import com.bg7yoz.ft8cn.R;

public class KeepStateNavHostFragment extends NavHostFragment {

    @NonNull
    @Override
    protected Navigator<? extends FragmentNavigator.Destination> createFragmentNavigator() {
        int containerId = getId();
        if (containerId == 0 || containerId == View.NO_ID) {//보기 ID 를 못 받은 경우의 대비
            containerId = R.id.fragmentContainerView;
        }
        return new KeepStateFragmentNavigator(requireContext(), getChildFragmentManager(), containerId);
    }
}
